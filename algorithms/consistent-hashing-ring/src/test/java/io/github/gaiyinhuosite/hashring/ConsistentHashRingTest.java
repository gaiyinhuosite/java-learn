package io.github.gaiyinhuosite.hashring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class ConsistentHashRingTest {

    @Test
    void walksClockwiseWrapsAndSkipsDuplicatePhysicalNodes() {
        Map<String, Long> table = new HashMap<>();
        table.put("A#0", 0L);
        table.put("A#1", 40L);
        table.put("B#0", 20L);
        table.put("C#0", 70L);
        table.put("k-low", -10L);
        table.put("k-exact-a", 0L);
        table.put("k-between", 10L);
        table.put("k-exact-b", 20L);
        table.put("k-before-second-a", 30L);
        table.put("k-on-second-a", 40L);
        table.put("k-before-c", 50L);
        table.put("k-exact-c", 70L);
        table.put("k-after-c", 80L);
        ConsistentHashRing<String> ring = new ConsistentHashRing<>(scripted(table));
        assertThrows(IllegalStateException.class, () -> ring.route("k-low"));
        ring.addNode("A", 2);
        ring.addNode("B", 1);
        ring.addNode("C", 1);

        assertEquals("A", ring.route("k-low"));
        assertEquals("A", ring.route("k-exact-a"));
        assertEquals("B", ring.route("k-between"));
        assertEquals("B", ring.route("k-exact-b"));
        assertEquals("A", ring.route("k-before-second-a"));
        assertEquals("A", ring.route("k-on-second-a"));
        assertEquals("C", ring.route("k-before-c"));
        assertEquals("C", ring.route("k-exact-c"));
        assertEquals("A", ring.route("k-after-c"));
        assertEquals(List.of("B", "A", "C"), ring.routeReplicas("k-between", 3));
        assertEquals(List.of("A", "C", "B"), ring.routeReplicas("k-before-second-a", 5));
        assertEquals(List.of("C", "A", "B"), ring.routeReplicas("k-exact-c", 3));
        assertEquals(List.of("A", "B"), ring.routeReplicas("k-after-c", 2));
        assertEquals(3, ring.routeReplicas("k-low", 10).size());
        assertEquals(3, new HashSet<>(ring.routeReplicas("k-on-second-a", 10)).size());
        assertEquals(ring.route("k-between"), ring.routeReplicas("k-between", 1).get(0));
    }

    @Test
    void replicasAreDistinctPhysicalNodesInClockwiseOrder() {
        Map<String, Long> table = new HashMap<>();
        table.put("A#0", 0L);
        table.put("B#0", 100L);
        table.put("C#0", 200L);
        table.put("C#1", 300L);
        for (int i = 0; i < 400; i++) {
            table.put("k" + i, (long) i);
        }
        ConsistentHashRing<String> ring = new ConsistentHashRing<>(scripted(table));
        ring.addNode("A", 1);
        ring.addNode("B", 1);
        ring.addNode("C", 2);

        assertEquals(List.of("B", "C", "A"), ring.routeReplicas("k1", 3));
        assertEquals(List.of("C", "A", "B"), ring.routeReplicas("k250", 8));
        assertEquals(List.of("A", "B", "C"), ring.routeReplicas("k0", 3));
        List<String> wrapped = ring.routeReplicas("k301", 3);
        assertEquals(List.of("A", "B", "C"), wrapped);
        assertEquals(wrapped.size(), new HashSet<>(wrapped).size());
        assertEquals(4, ring.virtualNodeCount());
        assertEquals(2, ring.weight("C"));
    }

    @Test
    void weightedVirtualNodesSplitKeysInProportion() {
        Map<String, Long> table = new HashMap<>();
        table.put("A#0", 0L);
        table.put("B#0", 100L);
        table.put("C#0", 200L);
        table.put("C#1", 300L);
        List<String> keys = new ArrayList<>();
        for (int i = 0; i < 400; i++) {
            table.put("k" + i, (long) i);
            keys.add("k" + i);
        }
        ConsistentHashRing<String> ring = new ConsistentHashRing<>(scripted(table));
        ring.addNode("A", 1);
        ring.addNode("B", 1);
        ring.addNode("C", 2);
        DistributionStats<String> stats = DistributionStats.measure(ring, keys);
        assertEquals(100, stats.counts().get("A"));
        assertEquals(100, stats.counts().get("B"));
        assertEquals(200, stats.counts().get("C"));
        assertEquals(0.25, stats.shares().get("A"), 0.0);
        assertEquals(0.25, stats.shares().get("B"), 0.0);
        assertEquals(0.50, stats.shares().get("C"), 0.0);

        ConsistentHashRing<String> real = new ConsistentHashRing<>(Murmur3Hash64.INSTANCE);
        real.addNode("A", 400);
        real.addNode("B", 800);
        real.addNode("C", 1200);
        List<String> sample = keys(40_000);
        DistributionStats<String> spread = DistributionStats.measure(real, sample);
        assertEquals(1.0 / 6.0, spread.shares().get("A"), 0.02);
        assertEquals(2.0 / 6.0, spread.shares().get("B"), 0.02);
        assertEquals(3.0 / 6.0, spread.shares().get("C"), 0.02);
        double shareSum = 0.0;
        for (double share : spread.shares().values()) {
            shareSum += share;
        }
        assertEquals(1.0, shareSum, 1e-9);
    }

    @Test
    void manyVirtualNodesLowerTheCoefficientOfVariation() {
        List<String> sample = keys(30_000);
        List<String> nodes = nodes(8);
        double one = variation(1, nodes, sample);
        double ten = variation(10, nodes, sample);
        double many = variation(150, nodes, sample);
        assertTrue(many < 0.15, "cv150=" + many);
        assertTrue(many < ten && ten < one, one + " " + ten + " " + many);
    }

    @Test
    void addingOrRemovingMovesAboutOneNthAndOnlyTouchesTheChangedNode() {
        int nodes = 8;
        int weight = 150;
        List<String> sample = keys(20_000);
        ConsistentHashRing<String> ring = populated(nodes, weight);
        DistributionStats<String> before = DistributionStats.measure(ring, sample);
        double added = DistributionStats.migrationPercentageOnAdd(ring, "extra", weight, sample);
        DistributionStats<String> afterAdd = DistributionStats.measure(ring, sample);
        assertEquals(added, afterAdd.migrationPercentage(before), 0.0);
        assertEquals(100.0 / (nodes + 1), added, 3.0, "add " + added);
        for (String key : sample) {
            String previous = before.assignments().get(key);
            String current = afterAdd.assignments().get(key);
            if (!previous.equals(current)) {
                assertEquals("extra", current, key);
            }
        }

        assertTrue(ring.removeNode("extra"));
        for (String key : sample) {
            assertEquals(before.assignments().get(key), ring.route(key), key);
        }

        ConsistentHashRing<String> shrinking = populated(nodes, weight);
        DistributionStats<String> beforeRemove = DistributionStats.measure(shrinking, sample);
        double removed = DistributionStats.migrationPercentageOnRemove(shrinking, "n0", sample);
        DistributionStats<String> afterRemove = DistributionStats.measure(shrinking, sample);
        assertEquals(100.0 / nodes, removed, 3.0, "remove " + removed);
        for (String key : sample) {
            String previous = beforeRemove.assignments().get(key);
            String current = afterRemove.assignments().get(key);
            if ("n0".equals(previous)) {
                assertNotEquals("n0", current, key);
            } else {
                assertEquals(previous, current, key);
            }
        }
    }

    @Test
    void sameInputsRouteTheSameWay() {
        List<String> sample = keys(1_000);
        ConsistentHashRing<String> left = populated(5, 12, new Md5Hash64());
        ConsistentHashRing<String> right = populated(5, 12, new Md5Hash64());
        for (String key : sample) {
            assertEquals(left.route(key), right.route(key));
            assertEquals(left.routeReplicas(key, 4), right.routeReplicas(key, 4));
        }
        ConsistentHashRing<String> otherHash = populated(5, 12, Fnv1aHash64.INSTANCE);
        int disagreements = 0;
        for (String key : sample) {
            if (!left.route(key).equals(otherHash.route(key))) {
                disagreements++;
            }
        }
        assertTrue(disagreements > 0);
    }

    @Test
    void hashCollisionIsSaltedAndAFailedInsertRollsBack() {
        HashFunction colliding = input -> input.equals("b#0#1") ? 9L : 5L;
        ConsistentHashRing<String> ring = new ConsistentHashRing<>(colliding);
        ring.addNode("a", 1);
        ring.addNode("b", 1);
        assertEquals(2, ring.virtualNodeCount());
        assertEquals(Set.of("a", "b"), new HashSet<>(ring.nodes()));

        ConsistentHashRing<String> stuck = new ConsistentHashRing<>(input -> 1L);
        stuck.addNode("a", 1);
        IllegalStateException failure = assertThrows(IllegalStateException.class, () -> stuck.addNode("b", 2));
        assertTrue(failure.getMessage().contains("collisions"));
        assertEquals(List.of("a"), stuck.nodes());
        assertEquals(1, stuck.virtualNodeCount());
        assertEquals("a", stuck.route("k"));

        ConsistentHashRing<String> partial = new ConsistentHashRing<>(input -> 1L);
        assertThrows(IllegalStateException.class, () -> partial.addNode("a", 2));
        assertEquals(0, partial.nodeCount());
        assertEquals(0, partial.virtualNodeCount());
        assertThrows(IllegalStateException.class, () -> partial.route("k"));
    }

    @Test
    void rejectsBadWeightsReplicasAndNulls() {
        assertThrows(NullPointerException.class, () -> new ConsistentHashRing<String>(null));
        ConsistentHashRing<String> ring = new ConsistentHashRing<>();
        assertThrows(IllegalArgumentException.class, () -> ring.addNode("a", 0));
        assertThrows(IllegalArgumentException.class, () -> ring.addNode("a", -4));
        assertThrows(NullPointerException.class, () -> ring.addNode(null, 1));
        assertThrows(IllegalStateException.class, () -> ring.route("k"));
        assertThrows(IllegalStateException.class, () -> ring.routeReplicas("k", 1));
        assertThrows(NullPointerException.class, () -> ring.route(null));
        assertThrows(IllegalArgumentException.class, () -> ring.routeReplicas("k", 0));
        assertThrows(IllegalArgumentException.class, () -> ring.routeReplicas("k", -1));
        ring.addNode("a", 3);
        assertThrows(IllegalStateException.class, () -> ring.addNode("a", 3));
        assertThrows(IllegalStateException.class, () -> ring.addNode("a", 1));
        assertEquals(3, ring.weight("a"));
        assertEquals(3, ring.virtualNodeCount());
        assertFalse(ring.removeNode("missing"));
        assertTrue(ring.removeNode("a"));
        assertFalse(ring.contains("a"));
        assertThrows(NullPointerException.class, () -> ring.removeNode(null));
        assertThrows(IllegalArgumentException.class, () -> ring.weight("a"));
        assertThrows(NullPointerException.class, () -> ring.contains(null));
    }

    @Test
    void concurrentReadersSeeAStableRing() throws Exception {
        ConsistentHashRing<String> ring = populated(6, 32);
        List<String> sample = keys(500);
        Map<String, String> expected = new HashMap<>();
        Map<String, List<String>> replicas = new HashMap<>();
        for (String key : sample) {
            expected.put(key, ring.route(key));
            replicas.put(key, ring.routeReplicas(key, 3));
        }
        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CyclicBarrier barrier = new CyclicBarrier(threads);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        try {
            for (int t = 0; t < threads; t++) {
                pool.submit(() -> {
                    try {
                        barrier.await(10, TimeUnit.SECONDS);
                        for (int round = 0; round < 10; round++) {
                            for (String key : sample) {
                                if (!expected.get(key).equals(ring.route(key))) {
                                    throw new AssertionError(key);
                                }
                                if (!replicas.get(key).equals(ring.routeReplicas(key, 3))) {
                                    throw new AssertionError("replicas " + key);
                                }
                            }
                        }
                    } catch (Throwable ex) {
                        failure.compareAndSet(null, ex);
                    }
                });
            }
            pool.shutdown();
            assertTrue(pool.awaitTermination(30, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
        rethrow(failure);
    }

    @Test
    void concurrentAddsAndRemovesKeepTheRingConsistent() throws Exception {
        ConsistentHashRing<String> ring = new ConsistentHashRing<>(new Fnv1aHash64());
        ring.addNode("base", 16);
        int threads = 6;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CyclicBarrier barrier = new CyclicBarrier(threads);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        try {
            for (int t = 0; t < threads; t++) {
                int id = t;
                pool.submit(() -> {
                    try {
                        barrier.await(10, TimeUnit.SECONDS);
                        if (id % 2 == 0) {
                            for (int i = 0; i < 80; i++) {
                                String owner = ring.route("k" + id + "-" + i);
                                if (owner == null) {
                                    throw new AssertionError("null route");
                                }
                                List<String> found = ring.routeReplicas("k" + i, 3);
                                if (found.isEmpty() || found.size() != new HashSet<>(found).size()) {
                                    throw new AssertionError(String.valueOf(found));
                                }
                            }
                        } else {
                            String mine = "extra-" + id;
                            for (int i = 0; i < 30; i++) {
                                ring.addNode(mine, 8);
                                ring.route("w" + id + "-" + i);
                                ring.routeReplicas("w" + i, 2);
                                if (!ring.removeNode(mine)) {
                                    throw new AssertionError("missing " + mine);
                                }
                            }
                            ring.addNode(mine, 12);
                        }
                    } catch (Throwable ex) {
                        failure.compareAndSet(null, ex);
                    }
                });
            }
            pool.shutdown();
            assertTrue(pool.awaitTermination(30, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
        rethrow(failure);
        assertTrue(ring.contains("base"));
        assertEquals(4, ring.nodeCount());
        assertEquals(16 + 3 * 12, ring.virtualNodeCount());
        for (int i = 0; i < 100; i++) {
            assertTrue(ring.nodes().contains(ring.route("probe-" + i)));
        }
    }

    private static double variation(int weight, List<String> nodes, List<String> sample) {
        ConsistentHashRing<String> ring = new ConsistentHashRing<>(Murmur3Hash64.INSTANCE);
        for (String node : nodes) {
            ring.addNode(node, weight);
        }
        return DistributionStats.measure(ring, sample).coefficientOfVariation();
    }

    private static ConsistentHashRing<String> populated(int count, int weight) {
        return populated(count, weight, Murmur3Hash64.INSTANCE);
    }

    private static ConsistentHashRing<String> populated(int count, int weight, HashFunction hash) {
        ConsistentHashRing<String> ring = new ConsistentHashRing<>(hash);
        for (int i = 0; i < count; i++) {
            ring.addNode("n" + i, weight);
        }
        return ring;
    }

    private static List<String> nodes(int count) {
        List<String> nodes = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            nodes.add("n" + i);
        }
        return nodes;
    }

    private static List<String> keys(int count) {
        List<String> keys = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            keys.add("k" + i);
        }
        return keys;
    }

    private static HashFunction scripted(Map<String, Long> table) {
        return input -> {
            Long value = table.get(input);
            if (value == null) {
                throw new IllegalStateException("unexpected hash input " + input);
            }
            return value;
        };
    }

    private static void rethrow(AtomicReference<Throwable> failure) {
        Throwable error = failure.get();
        if (error != null) {
            throw new AssertionError(error.getMessage(), error);
        }
    }
}
