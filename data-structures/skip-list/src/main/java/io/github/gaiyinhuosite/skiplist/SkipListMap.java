package io.github.gaiyinhuosite.skiplist;

import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Random;
import java.util.random.RandomGenerator;

/**
 * Ordered map implemented as a skip list.
 *
 * <p>Each node stores a tower of forward pointers. A search starts at the top and drops down,
 * so the expected cost of get, put, and remove is O(log n) when heights are geometric with
 * p = 1/2. This class is not thread-safe. {@code null} keys and values are rejected, so a
 * {@code null} from {@link #get} means the key is absent.
 */
public final class SkipListMap<K extends Comparable<? super K>, V> {

    public static final int MAX_LEVEL = 16;
    private static final double PROBABILITY = 0.5d;

    private final RandomGenerator random;
    private final Node<K, V> head;
    private int level = 1;
    private int size;

    public SkipListMap() {
        this(new Random());
    }

    public SkipListMap(RandomGenerator random) {
        this.random = Objects.requireNonNull(random, "random");
        this.head = new Node<>(null, null, MAX_LEVEL);
    }

    public int size() {
        return size;
    }

    public boolean isEmpty() {
        return size == 0;
    }

    /** Highest level currently in use. An empty list reports 1. The cap is {@link #MAX_LEVEL}. */
    public int height() {
        return level;
    }

    public boolean containsKey(K key) {
        return find(key) != null;
    }

    public V get(K key) {
        Node<K, V> node = find(key);
        return node == null ? null : node.value;
    }

    public V put(K key, V value) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(value, "value");
        Node<K, V>[] update = predecessors(key);
        Node<K, V> next = update[0].next[0];
        if (next != null && next.key.compareTo(key) == 0) {
            V previous = next.value;
            next.value = value;
            return previous;
        }
        int height = randomHeight();
        if (height > level) {
            for (int i = level; i < height; i++) {
                update[i] = head;
            }
            level = height;
        }
        Node<K, V> created = new Node<>(key, value, height);
        for (int i = 0; i < height; i++) {
            created.next[i] = update[i].next[i];
            update[i].next[i] = created;
        }
        size++;
        return null;
    }

    public V remove(K key) {
        Objects.requireNonNull(key, "key");
        Node<K, V>[] update = predecessors(key);
        Node<K, V> node = update[0].next[0];
        if (node == null || node.key.compareTo(key) != 0) {
            return null;
        }
        for (int i = 0; i < node.next.length; i++) {
            update[i].next[i] = node.next[i];
        }
        while (level > 1 && head.next[level - 1] == null) {
            level--;
        }
        size--;
        return node.value;
    }

    public K firstKey() {
        Node<K, V> first = head.next[0];
        if (first == null) {
            throw new NoSuchElementException("empty");
        }
        return first.key;
    }

    public K lastKey() {
        Node<K, V> cursor = head;
        for (int i = level - 1; i >= 0; i--) {
            while (cursor.next[i] != null) {
                cursor = cursor.next[i];
            }
        }
        if (cursor == head) {
            throw new NoSuchElementException("empty");
        }
        return cursor.key;
    }

    /** Least key greater than or equal to {@code key}, or null. */
    public K ceilingKey(K key) {
        Node<K, V> next = predecessors(Objects.requireNonNull(key, "key"))[0].next[0];
        return next == null ? null : next.key;
    }

    /** Greatest key less than or equal to {@code key}, or null. */
    public K floorKey(K key) {
        Objects.requireNonNull(key, "key");
        Node<K, V>[] update = predecessors(key);
        Node<K, V> next = update[0].next[0];
        if (next != null && next.key.compareTo(key) == 0) {
            return next.key;
        }
        return update[0] == head ? null : update[0].key;
    }

    /** Least key strictly greater than {@code key}, or null. */
    public K higherKey(K key) {
        Objects.requireNonNull(key, "key");
        Node<K, V> next = predecessors(key)[0].next[0];
        if (next != null && next.key.compareTo(key) == 0) {
            next = next.next[0];
        }
        return next == null ? null : next.key;
    }

    /** Greatest key strictly less than {@code key}, or null. */
    public K lowerKey(K key) {
        Node<K, V> previous = predecessors(Objects.requireNonNull(key, "key"))[0];
        return previous == head ? null : previous.key;
    }

    public List<K> keys() {
        List<K> keys = new ArrayList<>(size);
        for (Node<K, V> node = head.next[0]; node != null; node = node.next[0]) {
            keys.add(node.key);
        }
        return keys;
    }

    /**
     * Throws if a level is unsorted, a tower is missing a lower link, or the size disagrees
     * with level 0. Tests call this after random edits.
     */
    void checkStructure() {
        if (level < 1 || level > MAX_LEVEL) {
            throw new IllegalStateException("height " + level);
        }
        int seen = 0;
        Node<K, V> previous = null;
        for (Node<K, V> node = head.next[0]; node != null; node = node.next[0]) {
            if (node.key == null || node.value == null) {
                throw new IllegalStateException("null entry");
            }
            if (previous != null && previous.key.compareTo(node.key) >= 0) {
                throw new IllegalStateException("level 0 is not strictly ordered");
            }
            if (node.next.length < 1 || node.next.length > level) {
                throw new IllegalStateException("node taller than the list");
            }
            previous = node;
            seen++;
        }
        if (seen != size) {
            throw new IllegalStateException("size " + size + " but level 0 has " + seen);
        }
        for (int i = level; i < MAX_LEVEL; i++) {
            if (head.next[i] != null) {
                throw new IllegalStateException("pointer above the current height");
            }
        }
        for (Node<K, V> node = head.next[0]; node != null; node = node.next[0]) {
            for (int i = 1; i < node.next.length; i++) {
                if (!linkedOnLevel(node, i)) {
                    throw new IllegalStateException("node missing on level " + i);
                }
            }
        }
    }

    private boolean linkedOnLevel(Node<K, V> target, int levelIndex) {
        for (Node<K, V> node = head.next[levelIndex]; node != null; node = node.next[levelIndex]) {
            if (node == target) {
                return true;
            }
        }
        return false;
    }

    private Node<K, V> find(K key) {
        Node<K, V> next = predecessors(Objects.requireNonNull(key, "key"))[0].next[0];
        if (next == null || next.key.compareTo(key) != 0) {
            return null;
        }
        return next;
    }

    /** Rightmost node strictly less than {@code key} at every level currently in use. */
    private Node<K, V>[] predecessors(K key) {
        Node<K, V>[] update = newTower();
        Node<K, V> cursor = head;
        for (int i = level - 1; i >= 0; i--) {
            while (cursor.next[i] != null && cursor.next[i].key.compareTo(key) < 0) {
                cursor = cursor.next[i];
            }
            update[i] = cursor;
        }
        return update;
    }

    private int randomHeight() {
        int height = 1;
        while (height < MAX_LEVEL && random.nextDouble() < PROBABILITY) {
            height++;
        }
        return height;
    }

    @SuppressWarnings("unchecked")
    private Node<K, V>[] newTower() {
        return (Node<K, V>[]) new Node<?, ?>[MAX_LEVEL];
    }

    private static final class Node<K, V> {
        final K key;
        V value;
        final Node<K, V>[] next;

        @SuppressWarnings("unchecked")
        Node(K key, V value, int height) {
            this.key = key;
            this.value = value;
            this.next = (Node<K, V>[]) new Node<?, ?>[height];
        }
    }
}
