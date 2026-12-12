package io.github.gaiyinhuosite.skiplistmap;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.Supplier;
import java.util.random.RandomGenerator;

/**
 * {@link SkipListMap} guarded by one unfair {@link ReentrantReadWriteLock}.
 *
 * <p>Lookups, range snapshots, iteration, and {@link #levelStats()} take the read lock, so they
 * share the map with other readers. {@link #put}, {@link #remove}, and {@link #clear} take the
 * write lock. The lock is released if the operation throws, including a rejected {@code null} or
 * an inverted range.
 *
 * <p>{@link #iterator()} copies the entries under the read lock and then walks that copy. The
 * snapshot does not track later writes, and its {@code remove} is unsupported. A single call is
 * atomic with respect to other calls on this wrapper; check-then-act sequences that use several
 * calls are not one critical section.
 */
public final class ConcurrentSkipListMapLite<K, V> implements Iterable<SkipListMap.Entry<K, V>> {

    private final ReentrantReadWriteLock lock = new ReentrantReadWriteLock();
    private final Lock readLock = lock.readLock();
    private final Lock writeLock = lock.writeLock();
    private final SkipListMap<K, V> map;

    /** Natural order and an unseeded generator. */
    public ConcurrentSkipListMapLite() {
        this(new SkipListMap<>());
    }

    /** Natural order. See {@link SkipListMap#SkipListMap(long)}. */
    public ConcurrentSkipListMapLite(long seed) {
        this(new SkipListMap<>(seed));
    }

    /** {@code comparator == null} selects natural order. */
    public ConcurrentSkipListMapLite(Comparator<? super K> comparator) {
        this(new SkipListMap<>(comparator));
    }

    /** {@code comparator == null} selects natural order. */
    public ConcurrentSkipListMapLite(Comparator<? super K> comparator, long seed) {
        this(new SkipListMap<>(comparator, seed));
    }

    /**
     * {@code comparator == null} selects natural order. The generator is used only while the write
     * lock is held for a new key, so it does not need to be thread-safe for this map alone. Do not
     * share one generator with another map that draws it at the same time.
     */
    public ConcurrentSkipListMapLite(Comparator<? super K> comparator, RandomGenerator random) {
        this(new SkipListMap<>(comparator, random));
    }

    private ConcurrentSkipListMapLite(SkipListMap<K, V> map) {
        this.map = map;
    }

    /** The comparator passed to the constructor, or {@code null} when keys use natural order. */
    public Comparator<? super K> comparator() {
        return map.comparator();
    }

    public int size() {
        return read(map::size);
    }

    public boolean isEmpty() {
        return read(map::isEmpty);
    }

    /** Highest lane currently in use. An empty map reports {@code 1}. */
    public int height() {
        return read(map::height);
    }

    public boolean containsKey(K key) {
        return read(() -> map.containsKey(key));
    }

    public V get(K key) {
        return read(() -> map.get(key));
    }

    /** Inserts or overwrites. Returns the previous value, or {@code null} if the key is new. */
    public V put(K key, V value) {
        return write(() -> map.put(key, value));
    }

    /** Removes {@code key}. Returns the old value, or {@code null} if it was absent. */
    public V remove(K key) {
        return write(() -> map.remove(key));
    }

    public void clear() {
        write(map::clear);
    }

    /** Least entry, or {@code null} when the map is empty. */
    public SkipListMap.Entry<K, V> firstEntry() {
        return read(map::firstEntry);
    }

    /** Greatest entry, or {@code null} when the map is empty. */
    public SkipListMap.Entry<K, V> lastEntry() {
        return read(map::lastEntry);
    }

    /** Greatest entry whose key is less than or equal to {@code key}, or {@code null}. */
    public SkipListMap.Entry<K, V> floorEntry(K key) {
        return read(() -> map.floorEntry(key));
    }

    /** Least entry whose key is greater than or equal to {@code key}, or {@code null}. */
    public SkipListMap.Entry<K, V> ceilingEntry(K key) {
        return read(() -> map.ceilingEntry(key));
    }

    /** Greatest entry whose key is strictly less than {@code key}, or {@code null}. */
    public SkipListMap.Entry<K, V> lowerEntry(K key) {
        return read(() -> map.lowerEntry(key));
    }

    /** Least entry whose key is strictly greater than {@code key}, or {@code null}. */
    public SkipListMap.Entry<K, V> higherEntry(K key) {
        return read(() -> map.higherEntry(key));
    }

    /**
     * Snapshot of the inclusive or exclusive range. Same bounds rules as
     * {@link SkipListMap#subMap}.
     */
    public List<SkipListMap.Entry<K, V>> subMap(
            K fromKey, boolean fromInclusive, K toKey, boolean toInclusive) {
        return read(() -> map.subMap(fromKey, fromInclusive, toKey, toInclusive));
    }

    /**
     * A point-in-time copy of the entries, in order. {@code remove} throws
     * {@link UnsupportedOperationException}.
     */
    @Override
    public Iterator<SkipListMap.Entry<K, V>> iterator() {
        readLock.lock();
        try {
            List<SkipListMap.Entry<K, V>> snapshot = new ArrayList<>(map.size());
            for (SkipListMap.Entry<K, V> entry : map) {
                snapshot.add(entry);
            }
            return List.copyOf(snapshot).iterator();
        } finally {
            readLock.unlock();
        }
    }

    public LevelStats levelStats() {
        return read(map::levelStats);
    }

    public String formatLevels() {
        return read(map::formatLevels);
    }

    /** See {@link SkipListMap#checkInvariants()}. The check runs under the read lock. */
    public void checkInvariants() {
        readLock.lock();
        try {
            map.checkInvariants();
        } finally {
            readLock.unlock();
        }
    }

    private <T> T read(Supplier<T> action) {
        readLock.lock();
        try {
            return action.get();
        } finally {
            readLock.unlock();
        }
    }

    private <T> T write(Supplier<T> action) {
        writeLock.lock();
        try {
            return action.get();
        } finally {
            writeLock.unlock();
        }
    }

    private void write(Runnable action) {
        writeLock.lock();
        try {
            action.run();
        } finally {
            writeLock.unlock();
        }
    }
}
