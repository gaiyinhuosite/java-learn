package io.github.gaiyinhuosite.hash;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ConsistentHashRingTest {

    @Test
    void walksClockwiseAndWraps() {
        ConsistentHashRing<String> ring = new ConsistentHashRing<>(1, scripted(Map.of(
                "A#0", -100L,
                "B#0", 50L,
                "C#0", 80L,
                "low", -200L,
                "mid", 0L,
                "afterB", 60L,
                "high", 90L,
                "exact", -100L)));

        assertThrows(IllegalStateException.class, () -> ring.locate("mid"));
        ring.addNode("A");
        ring.addNode("B");

        assertEquals("A", ring.locate("low"));
        assertEquals("A", ring.locate("exact"));
        assertEquals("B", ring.locate("mid"));
        assertEquals("A", ring.locate("afterB"));
        assertEquals("A", ring.locate("high"));

        ring.addNode("C");
        assertEquals("B", ring.locate("mid"));
        assertEquals("C", ring.locate("afterB"));
        assertEquals("A", ring.locate("high"));
        assertEquals(List.of("B", "C", "A"), ring.locateMany("mid", 3));
        assertEquals(List.of("A", "B"), ring.locateMany("high", 2));
        assertEquals(3, ring.locateMany("high", 10).size());
        assertEquals(ring.locate("mid"), ring.locateMany("mid", 1).get(0));
    }

    @Test
    void addingANodeMovesOnlyKeysThatLandOnIt() {
        ConsistentHashRing<String> ring = new ConsistentHashRing<>(64);
        ring.addNode("a");
        ring.addNode("b");
        ring.addNode("c");
        int keys = 4_000;
        List<String> sample = sample(keys);
        Map<String, String> before = owners(ring, sample);

        ring.addNode("d");
        int moved = 0;
        for (String key : sample) {
            String now = ring.locate(key);
            if (!now.equals(before.get(key))) {
                assertEquals("d", now, key);
                moved++;
            }
        }
        assertTrue(moved > 0, "new node took no keys");
        assertTrue(moved < keys / 2, "moved " + moved);

        assertTrue(ring.removeNode("d"));
        for (String key : sample) {
            assertEquals(before.get(key), ring.locate(key), key);
        }
        assertFalse(ring.removeNode("d"));
    }

    @Test
    void virtualNodesSpreadKeys() {
        ConsistentHashRing<String> ring = new ConsistentHashRing<>(128);
        List<String> nodes = List.of("n1", "n2", "n3", "n4", "n5");
        nodes.forEach(ring::addNode);
        int keys = 20_000;
        Map<String, Integer> counts = ring.countKeys(sample(keys));
        int average = keys / nodes.size();
        for (int count : counts.values()) {
            assertTrue(count > average / 2 && count < average * 2, counts.toString());
        }
        assertEquals(nodes.size() * 128, ring.virtualNodeCount());
    }

    @Test
    void duplicateAddIsIdempotentAndPreferenceListHasNoRepeats() {
        ConsistentHashRing<String> ring = new ConsistentHashRing<>(32);
        ring.addNode("a");
        ring.addNode("a");
        ring.addNode("b");
        ring.addNode("c");
        assertEquals(3, ring.nodeCount());
        assertEquals(96, ring.virtualNodeCount());

        List<String> order = ring.locateMany("sample-key", 10);
        assertEquals(3, order.size());
        assertEquals(3, new HashSet<>(order).size());
        assertEquals(ring.locate("sample-key"), order.get(0));
    }

    @Test
    void hashCollisionIsSaltedUntilThePointIsFree() {
        HashFunction hash = input -> input.endsWith("#0") ? 100L : Integer.toUnsignedLong(input.hashCode());
        ConsistentHashRing<String> ring = new ConsistentHashRing<>(2, hash);
        ring.addNode("a");
        ring.addNode("b");
        assertEquals(4, ring.virtualNodeCount());
        assertTrue(Set.of("a", "b").contains(ring.locate("k")));
    }

    @Test
    void constantHashGivesUpInsteadOfLooping() {
        ConsistentHashRing<String> ring = new ConsistentHashRing<>(1, input -> 1L);
        ring.addNode("a");
        IllegalStateException failure = assertThrows(IllegalStateException.class, () -> ring.addNode("b"));
        assertTrue(failure.getMessage().contains("collisions"));
        assertEquals(Set.of("a"), ring.nodes());
        assertEquals("a", ring.locate("k"));
        assertEquals(1, ring.virtualNodeCount());
    }

    @Test
    void sha256PrefixIsStable() {
        assertEquals(ConsistentHashRing.sha256Prefix("nav-201"), ConsistentHashRing.sha256Prefix("nav-201"));
        assertTrue(ConsistentHashRing.sha256Prefix("a") != ConsistentHashRing.sha256Prefix("b"));
    }

    @Test
    void rejectsBadArguments() {
        assertThrows(IllegalArgumentException.class, () -> new ConsistentHashRing<String>(0));
        assertThrows(NullPointerException.class, () -> new ConsistentHashRing<String>(1, null));
        ConsistentHashRing<String> ring = new ConsistentHashRing<>(4);
        assertThrows(NullPointerException.class, () -> ring.addNode(null));
        assertThrows(NullPointerException.class, () -> ring.locate(null));
        assertThrows(IllegalArgumentException.class, () -> ring.locateMany("k", 0));
        ring.addNode("a");
        assertThrows(NullPointerException.class, () -> ring.removeNode(null));
    }

    @Test
    void balanceMainRuns() {
        RingBalanceMain.main(new String[] {"8", "200", "3"});
    }

    private static List<String> sample(int keys) {
        List<String> sample = new ArrayList<>(keys);
        for (int i = 0; i < keys; i++) {
            sample.add("k" + i);
        }
        return sample;
    }

    private static Map<String, String> owners(ConsistentHashRing<String> ring, List<String> keys) {
        Map<String, String> owners = new java.util.HashMap<>();
        for (String key : keys) {
            owners.put(key, ring.locate(key));
        }
        return owners;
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
}
