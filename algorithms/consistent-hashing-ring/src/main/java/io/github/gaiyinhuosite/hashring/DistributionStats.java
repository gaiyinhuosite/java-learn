package io.github.gaiyinhuosite.hashring;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * How a set of keys landed on a ring: per-node share, spread, and how many keys move when the
 * membership changes.
 *
 * <p>Standard deviation is the population standard deviation of the per-node key counts, including
 * nodes that received nothing. The imbalance ratio is the largest count divided by the mean count.
 * The coefficient of variation is that standard deviation divided by the mean. Migration percentage
 * is {@code 100 * (keys whose owner changed) / keyCount}, for one add or one remove.
 */
public final class DistributionStats<N> {

    private final Map<N, Integer> counts;
    private final Map<N, Double> shares;
    private final Map<String, N> assignments;
    private final double standardDeviation;
    private final double maxAvgImbalance;
    private final double coefficientOfVariation;
    private final int totalKeys;

    private DistributionStats(
            Map<N, Integer> counts,
            Map<N, Double> shares,
            Map<String, N> assignments,
            double standardDeviation,
            double maxAvgImbalance,
            double coefficientOfVariation,
            int totalKeys) {
        this.counts = counts;
        this.shares = shares;
        this.assignments = assignments;
        this.standardDeviation = standardDeviation;
        this.maxAvgImbalance = maxAvgImbalance;
        this.coefficientOfVariation = coefficientOfVariation;
        this.totalKeys = totalKeys;
    }

    /** Routes every key. The ring must already contain nodes, and it must not change mid-call. */
    public static <N> DistributionStats<N> measure(ConsistentHashRing<N> ring, Collection<String> keys) {
        Objects.requireNonNull(ring, "ring");
        Objects.requireNonNull(keys, "keys");
        Map<String, N> assignments = new LinkedHashMap<>();
        for (String key : keys) {
            Objects.requireNonNull(key, "key");
            assignments.put(key, ring.route(key));
        }
        return of(ring.nodes(), assignments);
    }

    /**
     * Builds stats from an assignment that is already known. Every owner must be one of
     * {@code nodes}. Duplicate keys in a map are already collapsed by the caller.
     */
    public static <N> DistributionStats<N> of(Collection<N> nodes, Map<String, N> assignments) {
        Objects.requireNonNull(nodes, "nodes");
        Objects.requireNonNull(assignments, "assignments");
        if (nodes.isEmpty()) {
            throw new IllegalArgumentException("nodes must not be empty");
        }
        Map<N, Integer> counts = new LinkedHashMap<>();
        for (N node : nodes) {
            Objects.requireNonNull(node, "node");
            if (counts.putIfAbsent(node, 0) != null) {
                throw new IllegalArgumentException("duplicate node");
            }
        }
        for (Map.Entry<String, N> entry : assignments.entrySet()) {
            Objects.requireNonNull(entry.getKey(), "key");
            N owner = Objects.requireNonNull(entry.getValue(), "owner");
            if (!counts.containsKey(owner)) {
                throw new IllegalArgumentException("assignment owner is not in the node set");
            }
            counts.merge(owner, 1, Integer::sum);
        }

        int nodeCount = counts.size();
        int total = assignments.size();
        double mean = total / (double) nodeCount;
        double sumSquares = 0.0;
        int max = 0;
        for (int count : counts.values()) {
            double delta = count - mean;
            sumSquares += delta * delta;
            if (count > max) {
                max = count;
            }
        }
        double deviation = Math.sqrt(sumSquares / nodeCount);
        double imbalance = mean == 0.0 ? 0.0 : max / mean;
        double variation = mean == 0.0 ? 0.0 : deviation / mean;

        Map<N, Double> shares = new LinkedHashMap<>();
        for (Map.Entry<N, Integer> entry : counts.entrySet()) {
            double share = total == 0 ? 0.0 : entry.getValue() / (double) total;
            shares.put(entry.getKey(), share);
        }
        return new DistributionStats<>(
                Collections.unmodifiableMap(counts),
                Collections.unmodifiableMap(shares),
                Collections.unmodifiableMap(new LinkedHashMap<>(assignments)),
                deviation,
                imbalance,
                variation,
                total);
    }

    /**
     * Adds {@code node} and returns the percentage of keys that changed owner. The node stays on
     * the ring.
     */
    public static <N> double migrationPercentageOnAdd(
            ConsistentHashRing<N> ring, N node, int weight, Collection<String> keys) {
        DistributionStats<N> before = measure(ring, keys);
        ring.addNode(node, weight);
        return measure(ring, keys).migrationPercentage(before);
    }

    /**
     * Removes {@code node} and returns the percentage of keys that changed owner. The node must be
     * on the ring.
     */
    public static <N> double migrationPercentageOnRemove(
            ConsistentHashRing<N> ring, N node, Collection<String> keys) {
        DistributionStats<N> before = measure(ring, keys);
        if (!ring.removeNode(node)) {
            throw new IllegalArgumentException("node is not on the ring");
        }
        return measure(ring, keys).migrationPercentage(before);
    }

    /** Percentage of keys whose owner differs. Both snapshots must name the same keys. */
    public double migrationPercentage(DistributionStats<N> earlier) {
        Objects.requireNonNull(earlier, "earlier");
        return migrationPercentage(earlier.assignments, assignments);
    }

    /** Percentage of keys whose mapped value differs. Both maps must name the same keys. */
    public static double migrationPercentage(Map<String, ?> before, Map<String, ?> after) {
        Objects.requireNonNull(before, "before");
        Objects.requireNonNull(after, "after");
        if (before.size() != after.size() || !before.keySet().equals(after.keySet())) {
            throw new IllegalArgumentException("assignments must cover the same keys");
        }
        if (before.isEmpty()) {
            return 0.0;
        }
        int moved = 0;
        for (Map.Entry<String, ?> entry : before.entrySet()) {
            if (!Objects.equals(entry.getValue(), after.get(entry.getKey()))) {
                moved++;
            }
        }
        return 100.0 * moved / before.size();
    }

    public Map<N, Integer> counts() {
        return counts;
    }

    public Map<N, Double> shares() {
        return shares;
    }

    public Map<String, N> assignments() {
        return assignments;
    }

    public double standardDeviation() {
        return standardDeviation;
    }

    public double maxAvgImbalance() {
        return maxAvgImbalance;
    }

    public double coefficientOfVariation() {
        return coefficientOfVariation;
    }

    public int totalKeys() {
        return totalKeys;
    }

    @Override
    public String toString() {
        return "DistributionStats{counts=" + counts
                + ", cv=" + coefficientOfVariation
                + ", max/avg=" + maxAvgImbalance
                + "}";
    }
}
