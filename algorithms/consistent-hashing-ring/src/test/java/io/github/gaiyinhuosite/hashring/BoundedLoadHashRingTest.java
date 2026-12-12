package io.github.gaiyinhuosite.hashring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class BoundedLoadHashRingTest {

    @Test
    void hotKeyStaysAtTheCapAndSpillsClockwise() {
        BoundedLoadHashRing<String> ring = scriptedRing(0.25);
        assertEquals("A", ring.route("hot"));
        List<String> owners = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            owners.add(ring.acquire("hot"));
            assertWithinCap(ring);
        }
        assertEquals(List.of("A", "B", "A", "B", "A", "B"), owners);
        assertEquals(3, ring.load("A"));
        assertEquals(3, ring.load("B"));
        assertEquals(0, ring.load("C"));
        assertEquals(6, ring.totalLoad());
        assertEquals(expectedCap(0.25, ring.totalLoad(), 3), ring.capacity());
        assertTrue(ring.load("A") < 6, "primary absorbed the whole hot key");

        ring.release("A");
        assertEquals(2, ring.load("A"));
        assertEquals(5, ring.totalLoad());
        assertEquals("A", ring.acquire("hot"));
        assertEquals(3, ring.load("A"));
    }

    @Test
    void secondKeySpillsWhenThePreferredNodeIsAlreadyFull() {
        BoundedLoadHashRing<String> ring = scriptedRing(0.25);
        assertEquals("A", ring.acquire("hot"));
        assertEquals("A", ring.route("other"));
        assertEquals("B", ring.acquire("other"));
        assertEquals(1, ring.load("A"));
        assertEquals(1, ring.load("B"));
        assertWithinCap(ring);
    }

    @Test
    void manyHotAcquiresUseMoreThanThePrimary() {
        BoundedLoadHashRing<String> ring = new BoundedLoadHashRing<>(0.25, Murmur3Hash64.INSTANCE);
        for (String node : List.of("n0", "n1", "n2", "n3")) {
            ring.addNode(node, 30);
        }
        String primary = ring.route("hot-key");
        int requests = 1_000;
        for (int i = 0; i < requests; i++) {
            ring.acquire("hot-key");
        }
        assertWithinCap(ring);
        assertEquals(requests, ring.totalLoad());
        assertTrue(ring.load(primary) <= ring.capacity());
        assertTrue(ring.load(primary) < requests);
        int used = 0;
        int sum = 0;
        for (String node : ring.nodes()) {
            int load = ring.load(node);
            sum += load;
            if (load > 0) {
                used++;
            }
        }
        assertEquals(requests, sum);
        assertTrue(used >= 2, "used=" + used);

        int held = ring.load(primary);
        for (int i = 0; i < held; i++) {
            ring.release(primary);
        }
        assertEquals(0, ring.load(primary));
        assertEquals(primary, ring.acquire("hot-key"));
    }

    @Test
    void releaseAndRemoveKeepTheTotalConsistent() {
        BoundedLoadHashRing<String> ring = scriptedRing(0.5);
        ring.acquire("hot");
        ring.acquire("hot");
        ring.acquire("hot");
        int before = ring.totalLoad();
        int dropped = ring.load("A");
        assertTrue(dropped > 0);
        assertTrue(ring.removeNode("A"));
        assertEquals(before - dropped, ring.totalLoad());
        assertFalse(ring.nodes().contains("A"));
        assertThrows(IllegalArgumentException.class, () -> ring.release("A"));
        assertThrows(IllegalArgumentException.class, () -> ring.load("A"));
        String only = ring.acquire("hot");
        assertTrue(only.equals("B") || only.equals("C"));
        int outstanding = ring.load(only);
        for (int i = 0; i < outstanding; i++) {
            ring.release(only);
        }
        assertEquals(0, ring.load(only));
        assertThrows(IllegalStateException.class, () -> ring.release(only));
    }

    @Test
    void emptyRingAndBadEpsilonAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> new BoundedLoadHashRing<String>(0.0));
        assertThrows(IllegalArgumentException.class, () -> new BoundedLoadHashRing<String>(-0.25));
        assertThrows(IllegalArgumentException.class, () -> new BoundedLoadHashRing<String>(Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> new BoundedLoadHashRing<String>(Double.POSITIVE_INFINITY));
        assertThrows(IllegalArgumentException.class, () -> new BoundedLoadHashRing<String>(Double.NEGATIVE_INFINITY));
        assertThrows(NullPointerException.class, () -> new BoundedLoadHashRing<String>(0.25, (HashFunction) null));

        BoundedLoadHashRing<String> ring = new BoundedLoadHashRing<>(0.25);
        assertThrows(IllegalStateException.class, () -> ring.acquire("k"));
        assertThrows(IllegalStateException.class, () -> ring.route("k"));
        assertThrows(IllegalStateException.class, () -> ring.capacity());
        assertThrows(IllegalArgumentException.class, () -> ring.addNode("a", 0));
        assertThrows(IllegalArgumentException.class, () -> ring.addNode("a", -2));
        assertThrows(NullPointerException.class, () -> ring.acquire(null));
        assertThrows(NullPointerException.class, () -> ring.release(null));
        ring.addNode("a", 2);
        assertEquals(0.25, ring.epsilon(), 0.0);
        assertEquals(expectedCap(0.25, 0, 1), ring.capacity());
        assertThrows(IllegalStateException.class, () -> ring.release("a"));
        assertFalse(ring.removeNode("missing"));
        assertThrows(IllegalStateException.class, () -> ring.addNode("a", 4));
        assertEquals(1, ring.nodeCount());
    }

    @Test
    void firstAcquireMatchesTheUnloadedRoute() {
        for (int i = 0; i < 20; i++) {
            BoundedLoadHashRing<String> fresh = new BoundedLoadHashRing<>(1.0, new Fnv1aHash64());
            fresh.addNode("a", 10);
            fresh.addNode("b", 10);
            fresh.addNode("c", 10);
            String key = "k" + i;
            assertEquals(fresh.route(key), fresh.acquire(key));
        }
    }

    @Test
    void concurrentAcquireAndReleaseReturnToZero() throws Exception {
        BoundedLoadHashRing<String> ring = new BoundedLoadHashRing<>(0.25, Murmur3Hash64.INSTANCE);
        for (int i = 0; i < 4; i++) {
            ring.addNode("n" + i, 20);
        }
        int threads = 8;
        int each = 50;
        runAll(threads, id -> {
            List<String> held = new ArrayList<>();
            for (int i = 0; i < each; i++) {
                held.add(ring.acquire("hot"));
                held.add(ring.acquire("k" + id + "-" + i));
            }
            for (String node : held) {
                ring.release(node);
            }
        });
        assertEquals(0, ring.totalLoad());
        for (String node : ring.nodes()) {
            assertEquals(0, ring.load(node));
        }
    }

    @Test
    void concurrentHotKeyStaysUnderTheCap() throws Exception {
        BoundedLoadHashRing<String> ring = new BoundedLoadHashRing<>(0.25, Murmur3Hash64.INSTANCE);
        for (int i = 0; i < 4; i++) {
            ring.addNode("n" + i, 16);
        }
        int threads = 8;
        int each = 80;
        runAll(threads, id -> {
            for (int i = 0; i < each; i++) {
                ring.acquire("hot");
            }
        });
        assertEquals(threads * each, ring.totalLoad());
        assertWithinCap(ring);
        int used = 0;
        int sum = 0;
        for (String node : ring.nodes()) {
            int load = ring.load(node);
            sum += load;
            if (load > 0) {
                used++;
            }
        }
        assertEquals(threads * each, sum);
        assertTrue(used >= 2, "used=" + used);
    }

    private static BoundedLoadHashRing<String> scriptedRing(double epsilon) {
        Map<String, Long> table = new HashMap<>();
        table.put("A#0", 10L);
        table.put("B#0", 20L);
        table.put("C#0", 30L);
        table.put("hot", 10L);
        table.put("other", 10L);
        BoundedLoadHashRing<String> ring = new BoundedLoadHashRing<>(epsilon, scripted(table));
        ring.addNode("A", 1);
        ring.addNode("B", 1);
        ring.addNode("C", 1);
        return ring;
    }

    private static void assertWithinCap(BoundedLoadHashRing<String> ring) {
        long cap = ring.capacity();
        assertEquals(expectedCap(ring.epsilon(), ring.totalLoad(), ring.nodeCount()), cap);
        for (String node : ring.nodes()) {
            assertTrue(ring.load(node) <= cap, node + " load=" + ring.load(node) + " cap=" + cap);
        }
    }

    private static long expectedCap(double epsilon, int totalLoad, int nodes) {
        double ratio = (1.0 + epsilon) * ((long) totalLoad + 1L) / (double) nodes;
        return (long) Math.ceil(ratio);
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

    private static void runAll(int threads, ThreadWork work) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CyclicBarrier barrier = new CyclicBarrier(threads);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        try {
            for (int t = 0; t < threads; t++) {
                int id = t;
                pool.submit(() -> {
                    try {
                        barrier.await(10, TimeUnit.SECONDS);
                        work.run(id);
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
        Throwable error = failure.get();
        if (error != null) {
            throw new AssertionError(error.getMessage(), error);
        }
    }

    @FunctionalInterface
    private interface ThreadWork {
        void run(int id) throws Exception;
    }
}
