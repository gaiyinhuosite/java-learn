package io.github.gaiyinhuosite.cache;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import java.util.PriorityQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Fixed-capacity LRU map with optional per-entry time-to-live.
 *
 * <p>Strict recency rewrites a linked list on every hit, so the map and the list share one lock.
 * Deadlines live on a min-heap. Replacing a TTL leaves the old heap node where it is; the node is
 * dropped when it surfaces and no longer matches the entry. Listeners run after the lock is
 * released.
 *
 * <p>A read moves the entry to the most-recent position and does not extend its deadline
 * (expire-after-write). Keys and values are non-null. {@code get} returns null only when the key
 * is absent, expired, or evicted. {@code size} purges expired entries first and returns the live
 * count.
 */
public final class ExpiringLruCache<K, V> implements AutoCloseable {

    private static final System.Logger LOG = System.getLogger(ExpiringLruCache.class.getName());
    private static final AtomicInteger CLEANER_IDS = new AtomicInteger();

    private final int capacity;
    private final long defaultTtlNanos;
    private final Ticker ticker;
    private final RemovalListener<K, V> listener;
    private final ReentrantLock lock = new ReentrantLock();
    private final HashMap<K, Node<K, V>> map;
    private final Node<K, V> head;
    private final Node<K, V> tail;
    private final PriorityQueue<Expiry<K, V>> expiryQueue;

    private volatile ScheduledExecutorService cleaner;
    private boolean closed;

    private long hits;
    private long misses;
    private long puts;
    private long evictions;
    private long expirations;
    private long explicitRemovals;

    private ExpiringLruCache(int capacity, long defaultTtlNanos, Ticker ticker, RemovalListener<K, V> listener) {
        this.capacity = capacity;
        this.defaultTtlNanos = defaultTtlNanos;
        this.ticker = ticker;
        this.listener = listener;
        this.map = new HashMap<>(initialMapCapacity(capacity));
        this.head = new Node<>(null, null);
        this.tail = new Node<>(null, null);
        head.next = tail;
        tail.prev = head;
        this.expiryQueue = new PriorityQueue<>();
    }

    public static <K, V> Builder<K, V> builder() {
        return new Builder<>();
    }

    public int capacity() {
        return capacity;
    }

    public V get(K key) {
        Objects.requireNonNull(key, "key");
        return access(notes -> {
            purgeExpired(ticker.nanoTime(), notes);
            Node<K, V> node = map.get(key);
            if (node == null) {
                misses++;
                return null;
            }
            moveToFront(node);
            hits++;
            return node.value;
        });
    }

    public V put(K key, V value) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(value, "value");
        return write(key, value, defaultTtlNanos > 0L, defaultTtlNanos);
    }

    public V put(K key, V value, Duration ttl) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(ttl, "ttl");
        long ttlNanos = toNanos(ttl);
        return write(key, value, true, ttlNanos);
    }

    public V remove(K key) {
        Objects.requireNonNull(key, "key");
        return access(notes -> {
            purgeExpired(ticker.nanoTime(), notes);
            Node<K, V> node = map.get(key);
            if (node == null) {
                return null;
            }
            return retire(node, RemovalCause.EXPLICIT, notes);
        });
    }

    public void clear() {
        access(notes -> {
            Node<K, V> node = tail.prev;
            while (node != head) {
                Node<K, V> older = node.prev;
                retire(node, RemovalCause.EXPLICIT, notes);
                node = older;
            }
            expiryQueue.clear();
            return null;
        });
    }

    public boolean containsKey(K key) {
        Objects.requireNonNull(key, "key");
        return access(notes -> {
            purgeExpired(ticker.nanoTime(), notes);
            return map.containsKey(key);
        });
    }

    /** Purges expired entries, then returns how many live entries remain. */
    public int size() {
        return access(notes -> {
            purgeExpired(ticker.nanoTime(), notes);
            return map.size();
        });
    }

    /** Drops expired entries. Safe to call after {@link #close()}, where it does nothing. */
    public void cleanUp() {
        List<RemovalNotification<K, V>> notes = newNotes();
        boolean dispatch = false;
        lock.lock();
        try {
            if (!closed) {
                purgeExpired(ticker.nanoTime(), notes);
                dispatch = true;
            }
        } finally {
            lock.unlock();
        }
        if (dispatch) {
            dispatch(notes);
        }
    }

    public CacheStats stats() {
        lock.lock();
        try {
            return new CacheStats(hits, misses, puts, evictions, expirations, explicitRemovals);
        } finally {
            lock.unlock();
        }
    }

    public void resetStats() {
        lock.lock();
        try {
            ensureOpen();
            hits = 0L;
            misses = 0L;
            puts = 0L;
            evictions = 0L;
            expirations = 0L;
            explicitRemovals = 0L;
        } finally {
            lock.unlock();
        }
    }

    @Override
    public void close() {
        lock.lock();
        try {
            closed = true;
        } finally {
            lock.unlock();
        }
        ScheduledExecutorService executor = cleaner;
        if (executor != null) {
            executor.shutdownNow();
        }
    }

    private V write(K key, V value, boolean expires, long ttlNanos) {
        return access(notes -> {
            long now = ticker.nanoTime();
            purgeExpired(now, notes);
            puts++;
            Node<K, V> node = map.get(key);
            if (node == null) {
                node = new Node<>(key, value);
                assignExpiry(node, now, expires, ttlNanos);
                map.put(key, node);
                insertAsMostRecent(node);
                enqueue(node);
                evictOverflow(notes);
                return null;
            }
            V previous = node.value;
            node.value = value;
            assignExpiry(node, now, expires, ttlNanos);
            moveToFront(node);
            enqueue(node);
            note(notes, key, previous, RemovalCause.REPLACED);
            return previous;
        });
    }

    private void evictOverflow(List<RemovalNotification<K, V>> notes) {
        while (map.size() > capacity) {
            Node<K, V> leastRecent = tail.prev;
            if (leastRecent == head) {
                break;
            }
            retire(leastRecent, RemovalCause.EVICTED, notes);
        }
    }

    private void purgeExpired(long now, List<RemovalNotification<K, V>> notes) {
        while (true) {
            Expiry<K, V> expiry = expiryQueue.peek();
            if (expiry == null) {
                break;
            }
            Node<K, V> node = expiry.node;
            boolean current = node.prev != null
                    && node.expires
                    && node.expireAtNanos == expiry.expireAtNanos;
            if (!current) {
                expiryQueue.poll();
                continue;
            }
            if (expiry.expireAtNanos > now) {
                break;
            }
            expiryQueue.poll();
            retire(node, RemovalCause.EXPIRED, notes);
        }
        compactExpiryQueue();
    }

    /**
     * Heap nodes are immutable, so a refreshed TTL cannot update the record already in the queue.
     * Those stale records stay until they reach the top. Compact when they dwarf the live set.
     */
    private void compactExpiryQueue() {
        long live = map.size();
        if (expiryQueue.size() <= live * 2L + 8L) {
            return;
        }
        PriorityQueue<Expiry<K, V>> fresh = new PriorityQueue<>(Math.max(map.size(), 1));
        for (Node<K, V> node : map.values()) {
            if (node.expires) {
                fresh.offer(new Expiry<>(node, node.expireAtNanos));
            }
        }
        expiryQueue.clear();
        expiryQueue.addAll(fresh);
    }

    private V retire(Node<K, V> node, RemovalCause cause, List<RemovalNotification<K, V>> notes) {
        if (node.prev != null) {
            detach(node);
            node.prev = null;
            node.next = null;
        }
        if (map.get(node.key) == node) {
            map.remove(node.key);
        }
        if (cause == RemovalCause.EXPIRED) {
            expirations++;
        } else if (cause == RemovalCause.EVICTED) {
            evictions++;
        } else if (cause == RemovalCause.EXPLICIT) {
            explicitRemovals++;
        }
        note(notes, node.key, node.value, cause);
        return node.value;
    }

    private void assignExpiry(Node<K, V> node, long now, boolean expires, long ttlNanos) {
        if (!expires) {
            node.expires = false;
            node.expireAtNanos = 0L;
            return;
        }
        node.expires = true;
        node.expireAtNanos = deadline(now, ttlNanos);
    }

    private void enqueue(Node<K, V> node) {
        if (node.expires) {
            expiryQueue.offer(new Expiry<>(node, node.expireAtNanos));
        }
    }

    private void detach(Node<K, V> node) {
        node.prev.next = node.next;
        node.next.prev = node.prev;
    }

    private void insertAsMostRecent(Node<K, V> node) {
        node.prev = head;
        node.next = head.next;
        head.next.prev = node;
        head.next = node;
    }

    private void moveToFront(Node<K, V> node) {
        if (head.next == node) {
            return;
        }
        detach(node);
        insertAsMostRecent(node);
    }

    private <T> T access(LockedAction<K, V, T> action) {
        List<RemovalNotification<K, V>> notes = newNotes();
        T result;
        lock.lock();
        try {
            ensureOpen();
            result = action.run(notes);
        } finally {
            lock.unlock();
        }
        dispatch(notes);
        return result;
    }

    private List<RemovalNotification<K, V>> newNotes() {
        if (listener == null) {
            return null;
        }
        return new ArrayList<>();
    }

    private void note(List<RemovalNotification<K, V>> notes, K key, V value, RemovalCause cause) {
        if (notes != null) {
            notes.add(new RemovalNotification<>(key, value, cause));
        }
    }

    private void dispatch(List<RemovalNotification<K, V>> notes) {
        if (notes == null || notes.isEmpty()) {
            return;
        }
        for (int i = 0; i < notes.size(); i++) {
            listener.onRemoval(notes.get(i));
        }
    }

    private void ensureOpen() {
        if (closed) {
            throw new IllegalStateException("cache is closed");
        }
    }

    private void startCleaner(Duration interval) {
        if (interval == null) {
            return;
        }
        long periodNanos = toNanos(interval);
        ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(task -> {
            Thread thread = new Thread(task, "ttl-lru-cleaner-" + CLEANER_IDS.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        });
        try {
            executor.scheduleWithFixedDelay(() -> {
                try {
                    cleanUp();
                } catch (Throwable failure) {
                    LOG.log(System.Logger.Level.WARNING, "expiry cleaner failed", failure);
                }
            }, periodNanos, periodNanos, TimeUnit.NANOSECONDS);
        } catch (RuntimeException failure) {
            executor.shutdownNow();
            throw failure;
        }
        this.cleaner = executor;
    }

    private static int initialMapCapacity(int capacity) {
        int capped = Math.min(capacity, 1 << 20);
        long sized = (long) capped * 4L / 3L + 1L;
        if (sized > Integer.MAX_VALUE) {
            return 1 << 30;
        }
        return (int) sized;
    }

    private static long toNanos(Duration ttl) {
        long nanos;
        try {
            nanos = ttl.toNanos();
        } catch (ArithmeticException ex) {
            throw new IllegalArgumentException("ttl is too large: " + ttl, ex);
        }
        if (nanos <= 0L) {
            throw new IllegalArgumentException("ttl must be positive: " + ttl);
        }
        return nanos;
    }

    private static long deadline(long now, long ttlNanos) {
        try {
            return Math.addExact(now, ttlNanos);
        } catch (ArithmeticException ex) {
            return Long.MAX_VALUE;
        }
    }

    /** Not thread-safe. Each {@link #build()} returns its own cache. */
    public static final class Builder<K, V> {
        private int capacity;
        private Duration defaultTtl;
        private RemovalListener<K, V> listener;
        private Ticker ticker = Ticker.SYSTEM;
        private Duration cleanerInterval;

        private Builder() {
        }

        public Builder<K, V> capacity(int capacity) {
            this.capacity = capacity;
            return this;
        }

        /** Used by {@link ExpiringLruCache#put(Object, Object)}. Null means entries do not expire. */
        public Builder<K, V> defaultTtl(Duration defaultTtl) {
            this.defaultTtl = defaultTtl;
            return this;
        }

        public Builder<K, V> removalListener(RemovalListener<K, V> listener) {
            this.listener = listener;
            return this;
        }

        public Builder<K, V> ticker(Ticker ticker) {
            this.ticker = Objects.requireNonNull(ticker, "ticker");
            return this;
        }

        /** Starts a daemon thread that calls {@link ExpiringLruCache#cleanUp()} on this interval. */
        public Builder<K, V> cleanerInterval(Duration cleanerInterval) {
            this.cleanerInterval = cleanerInterval;
            return this;
        }

        public ExpiringLruCache<K, V> build() {
            if (capacity <= 0) {
                throw new IllegalArgumentException("capacity must be positive");
            }
            if (defaultTtl != null && (defaultTtl.isZero() || defaultTtl.isNegative())) {
                throw new IllegalArgumentException("defaultTtl must be positive");
            }
            if (cleanerInterval != null && (cleanerInterval.isZero() || cleanerInterval.isNegative())) {
                throw new IllegalArgumentException("cleanerInterval must be positive");
            }
            long ttlNanos = defaultTtl == null ? 0L : toNanos(defaultTtl);
            ExpiringLruCache<K, V> cache = new ExpiringLruCache<>(capacity, ttlNanos, ticker, listener);
            cache.startCleaner(cleanerInterval);
            return cache;
        }
    }

    @FunctionalInterface
    private interface LockedAction<K, V, T> {
        T run(List<RemovalNotification<K, V>> notes);
    }

    private static final class Node<K, V> {
        final K key;
        V value;
        boolean expires;
        long expireAtNanos;
        Node<K, V> prev;
        Node<K, V> next;

        Node(K key, V value) {
            this.key = key;
            this.value = value;
        }
    }

    /** Captured deadline. The node's fields may change later; this record must not. */
    private static final class Expiry<K, V> implements Comparable<Expiry<K, V>> {
        final Node<K, V> node;
        final long expireAtNanos;

        Expiry(Node<K, V> node, long expireAtNanos) {
            this.node = node;
            this.expireAtNanos = expireAtNanos;
        }

        @Override
        public int compareTo(Expiry<K, V> other) {
            return Long.compare(expireAtNanos, other.expireAtNanos);
        }
    }
}
