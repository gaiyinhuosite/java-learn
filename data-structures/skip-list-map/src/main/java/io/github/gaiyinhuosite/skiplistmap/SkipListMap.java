package io.github.gaiyinhuosite.skiplistmap;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.ConcurrentModificationException;
import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Random;
import java.util.random.RandomGenerator;

/**
 * Ordered map implemented as a skip list.
 *
 * <p>Each node holds one key and a tower of forward pointers. A search starts at the top lane and
 * drops down, so get, put, remove, and the neighbor lookups are expected O(log n) when tower
 * heights are geometric with {@link #LEVEL_PROBABILITY} {@code = 1/2}. The bottom lane is a sorted
 * linked list of every key. This class is not thread-safe; use {@link ConcurrentSkipListMapLite}
 * when writers and readers share the map. {@code null} keys and values are rejected, so a
 * {@code null} from {@link #get} means the key is absent.
 *
 * <p>A {@code null} comparator selects the keys' natural order, and the keys must then implement
 * {@link Comparable}. Comparison uses that ordering, not {@link Object#equals}: two keys that
 * compare as {@code 0} are the same map key, and an overwrite keeps the key object already stored.
 * Tower height is rolled only when a new key is inserted. Passing the same {@link RandomGenerator}
 * seed and inserting new keys in the same order reproduces the towers.
 */
public final class SkipListMap<K, V> implements Iterable<SkipListMap.Entry<K, V>> {

    /** Tallest tower this map will build. Enough for any map whose size fits in an {@code int}. */
    public static final int MAX_LEVEL = 32;

    /** Probability of growing one more level. One half makes the expected tower height about 2. */
    public static final double LEVEL_PROBABILITY = 0.5d;

    private final Comparator<? super K> comparator;
    private final RandomGenerator random;
    private final Node<K, V> head;
    private int level = 1;
    private int size;
    private int modCount;

    /** Natural order and an unseeded generator. */
    public SkipListMap() {
        this(null, new Random());
    }

    /** Natural order. The same seed and the same sequence of new keys rebuild the same towers. */
    public SkipListMap(long seed) {
        this(null, new Random(seed));
    }

    /** {@code comparator == null} selects natural order. */
    public SkipListMap(Comparator<? super K> comparator) {
        this(comparator, new Random());
    }

    /** {@code comparator == null} selects natural order. */
    public SkipListMap(Comparator<? super K> comparator, long seed) {
        this(comparator, new Random(seed));
    }

    /**
     * {@code comparator == null} selects natural order. The generator is drawn only while inserting
     * a key that is not already present.
     */
    public SkipListMap(Comparator<? super K> comparator, RandomGenerator random) {
        this.comparator = comparator;
        this.random = Objects.requireNonNull(random, "random");
        this.head = new Node<>(null, null, MAX_LEVEL);
    }

    /** The comparator passed to the constructor, or {@code null} when keys use natural order. */
    public Comparator<? super K> comparator() {
        return comparator;
    }

    public int size() {
        return size;
    }

    public boolean isEmpty() {
        return size == 0;
    }

    /** Highest lane currently in use. An empty map reports {@code 1}. */
    public int height() {
        return level;
    }

    public boolean containsKey(K key) {
        return find(Objects.requireNonNull(key, "key")) != null;
    }

    public V get(K key) {
        Node<K, V> node = find(Objects.requireNonNull(key, "key"));
        return node == null ? null : node.value;
    }

    /** Inserts or overwrites. Returns the previous value, or {@code null} if the key is new. */
    public V put(K key, V value) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(value, "value");
        Node<K, V>[] update = predecessors(key);
        Node<K, V> next = update[0].next[0];
        if (next != null && compare(next.key, key) == 0) {
            V previous = next.value;
            next.value = value;
            modCount++;
            return previous;
        }
        int tower = randomHeight();
        if (tower > level) {
            for (int i = level; i < tower; i++) {
                update[i] = head;
            }
            level = tower;
        }
        Node<K, V> created = new Node<>(key, value, tower);
        for (int i = 0; i < tower; i++) {
            created.next[i] = update[i].next[i];
            update[i].next[i] = created;
        }
        size++;
        modCount++;
        return null;
    }

    /** Removes {@code key}. Returns the old value, or {@code null} if it was absent. */
    public V remove(K key) {
        Objects.requireNonNull(key, "key");
        Node<K, V>[] update = predecessors(key);
        Node<K, V> node = update[0].next[0];
        if (node == null || compare(node.key, key) != 0) {
            return null;
        }
        for (int i = 0; i < node.next.length; i++) {
            update[i].next[i] = node.next[i];
        }
        while (level > 1 && head.next[level - 1] == null) {
            level--;
        }
        size--;
        modCount++;
        return node.value;
    }

    /** Drops every key. An empty map stays empty and does not disturb iterators that are done. */
    public void clear() {
        if (size == 0) {
            return;
        }
        for (int i = 0; i < level; i++) {
            head.next[i] = null;
        }
        size = 0;
        level = 1;
        modCount++;
    }

    /** Least entry, or {@code null} when the map is empty. */
    public Entry<K, V> firstEntry() {
        Node<K, V> first = head.next[0];
        return first == null ? null : first.snapshot();
    }

    /** Greatest entry, or {@code null} when the map is empty. */
    public Entry<K, V> lastEntry() {
        if (head.next[0] == null) {
            return null;
        }
        Node<K, V> cursor = head;
        for (int i = level - 1; i >= 0; i--) {
            while (cursor.next[i] != null) {
                cursor = cursor.next[i];
            }
        }
        return cursor == head ? null : cursor.snapshot();
    }

    /** Greatest entry whose key is less than or equal to {@code key}, or {@code null}. */
    public Entry<K, V> floorEntry(K key) {
        Objects.requireNonNull(key, "key");
        Node<K, V>[] update = predecessors(key);
        Node<K, V> next = update[0].next[0];
        if (next != null && compare(next.key, key) == 0) {
            return next.snapshot();
        }
        return update[0] == head ? null : update[0].snapshot();
    }

    /** Least entry whose key is greater than or equal to {@code key}, or {@code null}. */
    public Entry<K, V> ceilingEntry(K key) {
        Objects.requireNonNull(key, "key");
        Node<K, V> next = predecessors(key)[0].next[0];
        return next == null ? null : next.snapshot();
    }

    /** Greatest entry whose key is strictly less than {@code key}, or {@code null}. */
    public Entry<K, V> lowerEntry(K key) {
        Objects.requireNonNull(key, "key");
        Node<K, V> previous = predecessors(key)[0];
        return previous == head ? null : previous.snapshot();
    }

    /** Least entry whose key is strictly greater than {@code key}, or {@code null}. */
    public Entry<K, V> higherEntry(K key) {
        Objects.requireNonNull(key, "key");
        Node<K, V> next = predecessors(key)[0].next[0];
        if (next != null && compare(next.key, key) == 0) {
            next = next.next[0];
        }
        return next == null ? null : next.snapshot();
    }

    /**
     * Snapshot of the entries from {@code fromKey} to {@code toKey}. The ends follow
     * {@code fromInclusive} and {@code toInclusive}. The list is a copy: later edits of the map do
     * not change it, and the list itself cannot be modified.
     *
     * @throws IllegalArgumentException if {@code fromKey} is strictly greater than {@code toKey}
     *     in this map's order
     */
    public List<Entry<K, V>> subMap(K fromKey, boolean fromInclusive, K toKey, boolean toInclusive) {
        Objects.requireNonNull(fromKey, "fromKey");
        Objects.requireNonNull(toKey, "toKey");
        int bound = compare(fromKey, toKey);
        if (bound > 0) {
            throw new IllegalArgumentException("fromKey > toKey: " + fromKey + " > " + toKey);
        }
        if (bound == 0 && (!fromInclusive || !toInclusive)) {
            return List.of();
        }
        Node<K, V> node = predecessors(fromKey)[0].next[0];
        if (node != null && !fromInclusive && compare(node.key, fromKey) == 0) {
            node = node.next[0];
        }
        List<Entry<K, V>> entries = new ArrayList<>();
        while (node != null) {
            int cmp = compare(node.key, toKey);
            if (cmp > 0 || (cmp == 0 && !toInclusive)) {
                break;
            }
            entries.add(node.snapshot());
            node = node.next[0];
        }
        return List.copyOf(entries);
    }

    /**
     * Entries in ascending order. The iterator is fail-fast and supports {@link Iterator#remove()}.
     */
    @Override
    public Iterator<Entry<K, V>> iterator() {
        return new EntryIterator();
    }

    /** Tower-height histogram of the keys currently stored. */
    public LevelStats levelStats() {
        int[] counts = new int[MAX_LEVEL + 1];
        for (Node<K, V> node = head.next[0]; node != null; node = node.next[0]) {
            counts[node.next.length]++;
        }
        return new LevelStats(level, MAX_LEVEL, counts);
    }

    /**
     * One line per lane, highest lane first. Lane 1 lists every key. Example:
     * {@code L2: HEAD -> 1 -> 4} then {@code L1: HEAD -> 1 -> 2 -> 3 -> 4}.
     */
    public String formatLevels() {
        StringBuilder text = new StringBuilder();
        for (int i = level - 1; i >= 0; i--) {
            text.append('L').append(i + 1).append(": HEAD");
            for (Node<K, V> node = head.next[i]; node != null; node = node.next[i]) {
                text.append(" -> ").append(node.key);
            }
            text.append('\n');
        }
        return text.toString();
    }

    /**
     * Throws {@link IllegalStateException} if a lane is unsorted, a tower is missing a lower link,
     * a pointer sits above the current height, or {@link #size()} disagrees with the bottom lane.
     */
    public void checkInvariants() {
        if (level < 1 || level > MAX_LEVEL) {
            throw new IllegalStateException("height " + level);
        }
        for (int i = level; i < MAX_LEVEL; i++) {
            if (head.next[i] != null) {
                throw new IllegalStateException("pointer above the current height");
            }
        }
        int[] reaching = new int[MAX_LEVEL + 1];
        int seen = 0;
        Node<K, V> previous = null;
        for (Node<K, V> node = head.next[0]; node != null; node = node.next[0]) {
            if (node.key == null || node.value == null) {
                throw new IllegalStateException("null entry");
            }
            if (node.next.length < 1 || node.next.length > MAX_LEVEL) {
                throw new IllegalStateException("illegal tower " + node.next.length);
            }
            if (previous != null && compare(previous.key, node.key) >= 0) {
                throw new IllegalStateException("level 1 is not strictly ordered");
            }
            for (int tower = 1; tower <= node.next.length; tower++) {
                reaching[tower]++;
            }
            previous = node;
            seen++;
            if (seen > size) {
                throw new IllegalStateException("cycle on level 1");
            }
        }
        if (seen != size) {
            throw new IllegalStateException("size " + size + " but level 1 has " + seen);
        }
        for (int i = 1; i < level; i++) {
            int onLevel = 0;
            Node<K, V> lower = head.next[0];
            Node<K, V> previousOnLevel = null;
            for (Node<K, V> node = head.next[i]; node != null; node = node.next[i]) {
                if (node.next.length <= i) {
                    throw new IllegalStateException("short node on level " + (i + 1));
                }
                if (previousOnLevel != null && compare(previousOnLevel.key, node.key) >= 0) {
                    throw new IllegalStateException("level " + (i + 1) + " is not strictly ordered");
                }
                boolean found = false;
                while (lower != null) {
                    if (lower == node) {
                        found = true;
                        break;
                    }
                    lower = lower.next[0];
                }
                if (!found) {
                    throw new IllegalStateException("level " + (i + 1) + " left the bottom lane");
                }
                lower = lower.next[0];
                previousOnLevel = node;
                onLevel++;
                if (onLevel > size) {
                    throw new IllegalStateException("cycle on level " + (i + 1));
                }
            }
            if (onLevel != reaching[i + 1]) {
                throw new IllegalStateException(
                        "level " + (i + 1) + " has " + onLevel + " nodes, towers claim " + reaching[i + 1]);
            }
        }
        int tallest = 0;
        for (int tower = MAX_LEVEL; tower >= 1; tower--) {
            if (reaching[tower] > 0) {
                tallest = tower;
                break;
            }
        }
        if (size == 0) {
            if (level != 1) {
                throw new IllegalStateException("empty height " + level);
            }
        } else if (tallest != level) {
            throw new IllegalStateException("height " + level + " but tallest tower is " + tallest);
        }
    }

    private Node<K, V> find(K key) {
        Node<K, V> next = predecessors(key)[0].next[0];
        if (next == null || compare(next.key, key) != 0) {
            return null;
        }
        return next;
    }

    /** Rightmost node strictly less than {@code key} on every lane currently in use. */
    private Node<K, V>[] predecessors(K key) {
        Node<K, V>[] update = newTower();
        Node<K, V> cursor = head;
        for (int i = level - 1; i >= 0; i--) {
            Node<K, V> next = cursor.next[i];
            while (next != null && compare(next.key, key) < 0) {
                cursor = next;
                next = cursor.next[i];
            }
            update[i] = cursor;
        }
        return update;
    }

    private int randomHeight() {
        int tower = 1;
        while (tower < MAX_LEVEL && random.nextDouble() < LEVEL_PROBABILITY) {
            tower++;
        }
        return tower;
    }

    private int compare(K left, K right) {
        if (comparator != null) {
            return comparator.compare(left, right);
        }
        return naturalCompare(left, right);
    }

    @SuppressWarnings("unchecked")
    private int naturalCompare(K left, K right) {
        return ((Comparable<? super K>) left).compareTo(right);
    }

    @SuppressWarnings("unchecked")
    private Node<K, V>[] newTower() {
        return (Node<K, V>[]) new Node<?, ?>[MAX_LEVEL];
    }

    /** One stored mapping. Equality uses {@code equals} on the key and the value. */
    public record Entry<K, V>(K key, V value) {
        public Entry {
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(value, "value");
        }
    }

    private static final class Node<K, V> {
        private final K key;
        private V value;
        private final Node<K, V>[] next;

        @SuppressWarnings("unchecked")
        private Node(K key, V value, int tower) {
            this.key = key;
            this.value = value;
            this.next = (Node<K, V>[]) new Node<?, ?>[tower];
        }

        private Entry<K, V> snapshot() {
            return new Entry<>(key, value);
        }
    }

    private final class EntryIterator implements Iterator<Entry<K, V>> {
        private Node<K, V> nextNode = head.next[0];
        private Node<K, V> current;
        private int expectedMod = modCount;

        @Override
        public boolean hasNext() {
            checkMod();
            return nextNode != null;
        }

        @Override
        public Entry<K, V> next() {
            checkMod();
            if (nextNode == null) {
                throw new NoSuchElementException();
            }
            current = nextNode;
            nextNode = nextNode.next[0];
            return current.snapshot();
        }

        @Override
        public void remove() {
            if (current == null) {
                throw new IllegalStateException();
            }
            checkMod();
            SkipListMap.this.remove(current.key);
            expectedMod = modCount;
            current = null;
        }

        private void checkMod() {
            if (expectedMod != modCount) {
                throw new ConcurrentModificationException();
            }
        }
    }
}
