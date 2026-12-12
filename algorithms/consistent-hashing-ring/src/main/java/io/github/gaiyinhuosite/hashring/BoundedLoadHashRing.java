package io.github.gaiyinhuosite.hashring;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * Consistent hashing with bounded loads (Mirrokni, Thorup, Zadimoghaddam).
 *
 * <p>{@link #acquire} walks clockwise from the key and returns the first physical node whose
 * active load is strictly below
 *
 * <pre>ceil((1 + epsilon) * (totalLoad + 1) / nodeCount)</pre>
 *
 * {@code epsilon} is the paper's ε, so the constant {@code c} is {@code 1 + epsilon}. The
 * {@code + 1} counts the request that is about to land. A hot key fills its preferred node and
 * then spills to the next clockwise node that still has room. {@link #release} drops one active
 * request from a node. With {@code epsilon > 0} there is always a node under the cap.
 *
 * <p>Membership changes and load updates share one {@link ReentrantReadWriteLock}. Removing a node
 * also drops whatever load it still held; a later release of that node fails.
 */
public final class BoundedLoadHashRing<N> {

    private final ConsistentHashRing<N> ring;
    private final double epsilon;
    private final Map<N, Integer> loads = new HashMap<>();
    private int totalLoad;
    private final ReentrantReadWriteLock lock = new ReentrantReadWriteLock();

    public BoundedLoadHashRing(double epsilon) {
        this(epsilon, Murmur3Hash64.INSTANCE);
    }

    public BoundedLoadHashRing(double epsilon, HashFunction hash) {
        this(epsilon, new ConsistentHashRing<>(hash));
    }

    private BoundedLoadHashRing(double epsilon, ConsistentHashRing<N> ring) {
        if (!(epsilon > 0.0) || Double.isInfinite(epsilon)) {
            throw new IllegalArgumentException("epsilon must be finite and positive");
        }
        this.epsilon = epsilon;
        this.ring = ring;
    }

    public double epsilon() {
        return epsilon;
    }

    public void addNode(N node, int weight) {
        lock.writeLock().lock();
        try {
            ring.addNode(node, weight);
        } finally {
            lock.writeLock().unlock();
        }
    }

    /**
     * Removes {@code node}. Outstanding load on that node is subtracted from the total and
     * discarded. Returns false when the node was not a member.
     */
    public boolean removeNode(N node) {
        Objects.requireNonNull(node, "node");
        lock.writeLock().lock();
        try {
            Integer active = loads.remove(node);
            if (active != null) {
                totalLoad -= active;
            }
            return ring.removeNode(node);
        } finally {
            lock.writeLock().unlock();
        }
    }

    /** Preferred owner, ignoring load. Matches {@link ConsistentHashRing#route(String)}. */
    public N route(String key) {
        lock.readLock().lock();
        try {
            return ring.route(key);
        } finally {
            lock.readLock().unlock();
        }
    }

    /** Assigns {@code key} to a node under the cap and counts one active request there. */
    public N acquire(String key) {
        Objects.requireNonNull(key, "key");
        lock.writeLock().lock();
        try {
            int nodes = ring.nodeCount();
            if (nodes == 0) {
                throw new IllegalStateException("ring has no nodes");
            }
            long cap = cap(nodes);
            for (N candidate : ring.routeReplicas(key, nodes)) {
                int current = loads.getOrDefault(candidate, 0);
                if (current < cap) {
                    loads.put(candidate, current + 1);
                    totalLoad++;
                    return candidate;
                }
            }
            throw new IllegalStateException("no node has spare capacity");
        } finally {
            lock.writeLock().unlock();
        }
    }

    /** Drops one active request from {@code node}. The node must be a member and have load. */
    public void release(N node) {
        Objects.requireNonNull(node, "node");
        lock.writeLock().lock();
        try {
            if (!ring.contains(node)) {
                throw new IllegalArgumentException("node is not on the ring");
            }
            Integer current = loads.get(node);
            if (current == null || current == 0) {
                throw new IllegalStateException("node has no active load");
            }
            if (current == 1) {
                loads.remove(node);
            } else {
                loads.put(node, current - 1);
            }
            totalLoad--;
        } finally {
            lock.writeLock().unlock();
        }
    }

    public int load(N node) {
        Objects.requireNonNull(node, "node");
        lock.readLock().lock();
        try {
            if (!ring.contains(node)) {
                throw new IllegalArgumentException("node is not on the ring");
            }
            return loads.getOrDefault(node, 0);
        } finally {
            lock.readLock().unlock();
        }
    }

    public int totalLoad() {
        lock.readLock().lock();
        try {
            return totalLoad;
        } finally {
            lock.readLock().unlock();
        }
    }

    /** Cap that the next {@link #acquire} will enforce. */
    public long capacity() {
        lock.readLock().lock();
        try {
            int nodes = ring.nodeCount();
            if (nodes == 0) {
                throw new IllegalStateException("ring has no nodes");
            }
            return cap(nodes);
        } finally {
            lock.readLock().unlock();
        }
    }

    public int nodeCount() {
        lock.readLock().lock();
        try {
            return ring.nodeCount();
        } finally {
            lock.readLock().unlock();
        }
    }

    public List<N> nodes() {
        lock.readLock().lock();
        try {
            return ring.nodes();
        } finally {
            lock.readLock().unlock();
        }
    }

    private long cap(int nodes) {
        double ratio = (1.0 + epsilon) * ((long) totalLoad + 1L) / (double) nodes;
        return (long) Math.ceil(ratio);
    }
}
