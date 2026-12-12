package io.github.gaiyinhuosite.hashring;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * Consistent hash ring. Each physical node owns {@code weight} virtual nodes.
 *
 * <p>A key belongs to the first virtual node clockwise from {@code hash(key)}. Clockwise order is
 * the successor in {@link Long} order, wrapping from the greatest hash to the least. Signed order
 * and unsigned 64-bit order are the same circle, so a {@link TreeMap} is a correct ring.
 *
 * <p>{@code weight} is how many virtual nodes that physical node receives. Positions are
 * {@code String.valueOf(node) + "#" + index}. Node identity is {@code equals}. Two nodes with the
 * same string form share a label only when those strings match; a hash collision is salted and
 * retried, and a failed insert leaves the ring unchanged.
 *
 * <p>Reads take the shared lock and writes take the exclusive lock of one
 * {@link ReentrantReadWriteLock}. The hash function runs outside the read lock and must be safe
 * for concurrent callers.
 */
public final class ConsistentHashRing<N> {

    private static final int COLLISION_LIMIT = 64;

    private final HashFunction hash;
    private final NavigableMap<Long, N> ring = new TreeMap<>();
    private final Map<N, List<Long>> locations = new LinkedHashMap<>();
    private final ReentrantReadWriteLock lock = new ReentrantReadWriteLock();

    public ConsistentHashRing() {
        this(Murmur3Hash64.INSTANCE);
    }

    public ConsistentHashRing(HashFunction hash) {
        this.hash = Objects.requireNonNull(hash, "hash");
    }

    /** Inserts {@code node} with {@code weight} virtual nodes. Weight must be positive. */
    public void addNode(N node, int weight) {
        Objects.requireNonNull(node, "node");
        if (weight <= 0) {
            throw new IllegalArgumentException("weight must be positive");
        }
        lock.writeLock().lock();
        try {
            if (locations.containsKey(node)) {
                throw new IllegalStateException("node already on the ring");
            }
            List<Long> points = placeAll(node, weight);
            for (Long point : points) {
                ring.put(point, node);
            }
            locations.put(node, List.copyOf(points));
        } finally {
            lock.writeLock().unlock();
        }
    }

    /** Drops {@code node} and its virtual nodes. Returns false when it was not on the ring. */
    public boolean removeNode(N node) {
        Objects.requireNonNull(node, "node");
        lock.writeLock().lock();
        try {
            List<Long> points = locations.remove(node);
            if (points == null) {
                return false;
            }
            for (Long point : points) {
                ring.remove(point);
            }
            return true;
        } finally {
            lock.writeLock().unlock();
        }
    }

    /** Physical node that owns {@code key}. */
    public N route(String key) {
        return routeReplicas(key, 1).get(0);
    }

    /**
     * Up to {@code replicaCount} distinct physical nodes, clockwise from {@code key}. The list is
     * shorter only when the ring has fewer physical nodes. The first entry is {@link #route}.
     */
    public List<N> routeReplicas(String key, int replicaCount) {
        Objects.requireNonNull(key, "key");
        if (replicaCount <= 0) {
            throw new IllegalArgumentException("replicaCount must be positive");
        }
        long point = hash.hash(key);
        lock.readLock().lock();
        try {
            if (ring.isEmpty()) {
                throw new IllegalStateException("ring has no nodes");
            }
            int want = Math.min(replicaCount, locations.size());
            List<N> found = new ArrayList<>(want);
            Set<N> seen = new HashSet<>();
            collect(ring.tailMap(point, true), found, seen, want);
            if (found.size() < want) {
                collect(ring.headMap(point, false), found, seen, want);
            }
            return List.copyOf(found);
        } finally {
            lock.readLock().unlock();
        }
    }

    public boolean contains(N node) {
        Objects.requireNonNull(node, "node");
        lock.readLock().lock();
        try {
            return locations.containsKey(node);
        } finally {
            lock.readLock().unlock();
        }
    }

    /** Virtual-node count of a node that is currently on the ring. */
    public int weight(N node) {
        Objects.requireNonNull(node, "node");
        lock.readLock().lock();
        try {
            List<Long> points = locations.get(node);
            if (points == null) {
                throw new IllegalArgumentException("node is not on the ring");
            }
            return points.size();
        } finally {
            lock.readLock().unlock();
        }
    }

    public int nodeCount() {
        lock.readLock().lock();
        try {
            return locations.size();
        } finally {
            lock.readLock().unlock();
        }
    }

    public int virtualNodeCount() {
        lock.readLock().lock();
        try {
            return ring.size();
        } finally {
            lock.readLock().unlock();
        }
    }

    /** Physical nodes in insertion order. */
    public List<N> nodes() {
        lock.readLock().lock();
        try {
            return List.copyOf(locations.keySet());
        } finally {
            lock.readLock().unlock();
        }
    }

    private void collect(NavigableMap<Long, N> slice, List<N> found, Set<N> seen, int want) {
        for (N node : slice.values()) {
            if (seen.add(node)) {
                found.add(node);
                if (found.size() == want) {
                    return;
                }
            }
        }
    }

    private List<Long> placeAll(N node, int weight) {
        List<Long> points = new ArrayList<>(weight);
        Set<Long> reserved = new HashSet<>();
        for (int i = 0; i < weight; i++) {
            points.add(place(vnodeKey(node, i), reserved));
        }
        return points;
    }

    private long place(String label, Set<Long> reserved) {
        int salt = 0;
        String current = label;
        while (true) {
            long point = hash.hash(current);
            if (!ring.containsKey(point) && reserved.add(point)) {
                return point;
            }
            salt++;
            if (salt > COLLISION_LIMIT) {
                throw new IllegalStateException("too many hash collisions for " + label);
            }
            current = label + "#" + salt;
        }
    }

    private static String vnodeKey(Object node, int index) {
        return String.valueOf(node) + "#" + index;
    }
}
