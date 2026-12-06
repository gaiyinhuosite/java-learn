package io.github.gaiyinhuosite.hash;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

/**
 * Consistent hash ring with a fixed number of virtual nodes per physical node.
 *
 * <p>A key belongs to the first virtual node clockwise from {@code hash(key)}, wrapping to the
 * minimum position when the key sits past every point. Adding a node takes only the keys that
 * land on its new virtual nodes; every other key keeps its owner. Node identity is {@code equals}.
 * Virtual-node positions are {@code String.valueOf(node) + "#" + index}, so two nodes with the
 * same string form share points only when those strings match.
 */
public final class ConsistentHashRing<N> {

    private static final int COLLISION_LIMIT = 64;

    private final int virtualNodes;
    private final HashFunction hash;
    private final NavigableMap<Long, N> ring = new TreeMap<>();
    private final Map<N, List<Long>> locations = new LinkedHashMap<>();

    public ConsistentHashRing(int virtualNodes) {
        this(virtualNodes, ConsistentHashRing::sha256Prefix);
    }

    public ConsistentHashRing(int virtualNodes, HashFunction hash) {
        if (virtualNodes <= 0) {
            throw new IllegalArgumentException("virtualNodes must be positive");
        }
        this.virtualNodes = virtualNodes;
        this.hash = Objects.requireNonNull(hash, "hash");
    }

    /** First 8 bytes of SHA-256, as a big-endian long. */
    public static long sha256Prefix(String value) {
        Objects.requireNonNull(value, "value");
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            long current = 0L;
            for (int i = 0; i < 8; i++) {
                current = (current << 8) | (digest[i] & 0xffL);
            }
            return current;
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException("SHA-256 is missing", failure);
        }
    }

    /** Inserts {@code node}. A second insert of an equal node does nothing. */
    public void addNode(N node) {
        Objects.requireNonNull(node, "node");
        if (locations.containsKey(node)) {
            return;
        }
        List<Long> points = new ArrayList<>(virtualNodes);
        Set<Long> reserved = new HashSet<>();
        for (int i = 0; i < virtualNodes; i++) {
            points.add(place(vnodeKey(node, i), reserved));
        }
        for (Long point : points) {
            ring.put(point, node);
        }
        locations.put(node, List.copyOf(points));
    }

    /** Drops {@code node}. Returns false when it was not on the ring. */
    public boolean removeNode(N node) {
        Objects.requireNonNull(node, "node");
        List<Long> points = locations.remove(node);
        if (points == null) {
            return false;
        }
        for (Long point : points) {
            ring.remove(point);
        }
        return true;
    }

    public N locate(String key) {
        return locateMany(key, 1).get(0);
    }

    /**
     * Up to {@code limit} distinct owners, clockwise from {@code key}. The list is shorter than
     * {@code limit} only when the ring has fewer physical nodes.
     */
    public List<N> locateMany(String key, int limit) {
        Objects.requireNonNull(key, "key");
        if (limit <= 0) {
            throw new IllegalArgumentException("limit must be positive");
        }
        if (ring.isEmpty()) {
            throw new IllegalStateException("ring has no nodes");
        }
        int want = Math.min(limit, locations.size());
        long point = hash.hash(key);
        List<N> found = new ArrayList<>(want);
        Set<N> seen = new HashSet<>();
        collect(ring.tailMap(point, true), found, seen, want);
        if (found.size() < want) {
            collect(ring.headMap(point, false), found, seen, want);
        }
        return List.copyOf(found);
    }

    public int nodeCount() {
        return locations.size();
    }

    public int virtualNodeCount() {
        return ring.size();
    }

    public Set<N> nodes() {
        return Set.copyOf(locations.keySet());
    }

    public Map<N, Integer> countKeys(Iterable<String> keys) {
        Map<N, Integer> counts = new LinkedHashMap<>();
        for (N node : locations.keySet()) {
            counts.put(node, 0);
        }
        for (String key : keys) {
            counts.merge(locate(key), 1, Integer::sum);
        }
        return counts;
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
