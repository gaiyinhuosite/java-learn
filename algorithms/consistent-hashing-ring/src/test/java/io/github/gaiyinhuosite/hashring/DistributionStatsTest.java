package io.github.gaiyinhuosite.hashring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class DistributionStatsTest {

    @Test
    void sharesDeviationAndImbalanceMatchTheCounts() {
        Map<String, String> assignments = new LinkedHashMap<>();
        assignments.put("k1", "a");
        assignments.put("k2", "b");
        assignments.put("k3", "b");
        assignments.put("k4", "c");
        assignments.put("k5", "c");
        assignments.put("k6", "c");
        DistributionStats<String> stats = DistributionStats.of(List.of("a", "b", "c"), assignments);

        assertEquals(1, stats.counts().get("a"));
        assertEquals(2, stats.counts().get("b"));
        assertEquals(3, stats.counts().get("c"));
        assertEquals(6, stats.totalKeys());
        assertEquals(1.0 / 6.0, stats.shares().get("a"), 1e-12);
        assertEquals(2.0 / 6.0, stats.shares().get("b"), 1e-12);
        assertEquals(3.0 / 6.0, stats.shares().get("c"), 1e-12);
        assertEquals(Math.sqrt(2.0 / 3.0), stats.standardDeviation(), 1e-12);
        assertEquals(1.5, stats.maxAvgImbalance(), 1e-12);
        assertEquals(Math.sqrt(2.0 / 3.0) / 2.0, stats.coefficientOfVariation(), 1e-12);
        assertTrue(stats.toString().contains("cv="));

        DistributionStats<String> single = DistributionStats.of(List.of("a"), Map.of("k", "a"));
        assertEquals(0.0, single.standardDeviation(), 0.0);
        assertEquals(1.0, single.maxAvgImbalance(), 0.0);
        assertEquals(0.0, single.coefficientOfVariation(), 0.0);
        assertEquals(1.0, single.shares().get("a"), 0.0);
    }

    @Test
    void migrationPercentageCountsKeysThatChangedOwner() {
        Map<String, String> before = new LinkedHashMap<>();
        before.put("k1", "a");
        before.put("k2", "a");
        before.put("k3", "b");
        before.put("k4", "b");
        Map<String, String> after = new LinkedHashMap<>(before);
        after.put("k2", "c");
        after.put("k4", "c");
        DistributionStats<String> earlier = DistributionStats.of(List.of("a", "b", "c"), before);
        DistributionStats<String> later = DistributionStats.of(List.of("a", "b", "c"), after);
        assertEquals(50.0, later.migrationPercentage(earlier), 0.0);
        assertEquals(50.0, DistributionStats.migrationPercentage(before, after), 0.0);

        DistributionStats<String> same = DistributionStats.of(List.of("a", "b", "c"), before);
        assertEquals(0.0, same.migrationPercentage(earlier), 0.0);

        Map<String, String> otherKeys = new LinkedHashMap<>();
        otherKeys.put("k1", "a");
        otherKeys.put("k9", "b");
        assertThrows(IllegalArgumentException.class,
                () -> DistributionStats.migrationPercentage(before, otherKeys));
    }

    @Test
    void emptyAssignmentsHaveZeroSpread() {
        DistributionStats<String> empty = DistributionStats.of(List.of("a", "b"), Map.of());
        assertEquals(0, empty.totalKeys());
        assertEquals(0, empty.counts().get("a"));
        assertEquals(0.0, empty.shares().get("b"), 0.0);
        assertEquals(0.0, empty.standardDeviation(), 0.0);
        assertEquals(0.0, empty.maxAvgImbalance(), 0.0);
        assertEquals(0.0, empty.coefficientOfVariation(), 0.0);
        assertEquals(0.0, empty.migrationPercentage(empty), 0.0);
    }

    @Test
    void rejectsBadSnapshots() {
        Map<String, String> assignments = Map.of("k", "a");
        assertThrows(IllegalArgumentException.class, () -> DistributionStats.of(List.of(), assignments));
        assertThrows(IllegalArgumentException.class,
                () -> DistributionStats.of(List.of("a", "a"), assignments));
        assertThrows(IllegalArgumentException.class,
                () -> DistributionStats.of(List.of("b"), assignments));
        assertThrows(NullPointerException.class, () -> DistributionStats.of(null, assignments));
        assertThrows(NullPointerException.class, () -> DistributionStats.of(List.of("a"), null));
        assertThrows(NullPointerException.class,
                () -> DistributionStats.migrationPercentage(null, assignments));
        ConsistentHashRing<String> ring = new ConsistentHashRing<>();
        assertThrows(IllegalStateException.class, () -> DistributionStats.measure(ring, List.of("k")));
        ring.addNode("a", 1);
        assertThrows(IllegalArgumentException.class,
                () -> DistributionStats.migrationPercentageOnRemove(ring, "missing", List.of("k")));
    }

    @Test
    void mainRunsTheComparison() {
        Main.main(new String[0]);
        assertThrows(IllegalArgumentException.class, () -> Main.main(new String[] {"extra"}));
    }
}
