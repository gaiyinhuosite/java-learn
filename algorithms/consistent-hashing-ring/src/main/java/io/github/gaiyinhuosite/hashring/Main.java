package io.github.gaiyinhuosite.hashring;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Compares 1, 10, and 150 virtual nodes on uniformity and key movement, then shows a hot key
 * spilling under bounded load.
 */
public final class Main {

    private static final int KEYS = 20_000;
    private static final int PHYSICAL = 8;

    private Main() {
    }

    public static void main(String[] args) {
        if (args.length > 0) {
            throw new IllegalArgumentException("usage: Main");
        }
        List<String> keys = sample(KEYS);
        System.out.println("keys=" + KEYS + " nodes=" + PHYSICAL + " hash=Murmur3Hash64");
        System.out.println("ideal add move " + pct(100.0 / (PHYSICAL + 1))
                + "% (1/" + (PHYSICAL + 1) + "); ideal remove move " + pct(100.0 / PHYSICAL)
                + "% (1/" + PHYSICAL + ")");
        System.out.printf(Locale.ROOT, "%8s %8s %8s %12s %14s%n",
                "vnodes", "cv", "max/avg", "addMove%", "removeMove%");
        for (int vnodes : new int[] {1, 10, 150}) {
            printUniformity(vnodes, keys);
        }
        System.out.println();
        printBounded();
    }

    private static void printUniformity(int vnodes, List<String> keys) {
        ConsistentHashRing<String> added = ring(vnodes);
        DistributionStats<String> beforeAdd = DistributionStats.measure(added, keys);
        double addMove = DistributionStats.migrationPercentageOnAdd(added, "extra", vnodes, keys);

        ConsistentHashRing<String> removed = ring(vnodes);
        double removeMove = DistributionStats.migrationPercentageOnRemove(removed, "n0", keys);

        System.out.printf(Locale.ROOT, "%8d %8s %8s %12s %14s%n",
                vnodes,
                pct(beforeAdd.coefficientOfVariation()),
                pct(beforeAdd.maxAvgImbalance()),
                pct(addMove),
                pct(removeMove));
    }

    private static void printBounded() {
        int requests = 4_000;
        double epsilon = 0.25;
        int weight = 40;
        BoundedLoadHashRing<String> hot = bounded(epsilon, weight);
        String primary = hot.route("hot-key");
        for (int i = 0; i < requests; i++) {
            hot.acquire("hot-key");
        }
        System.out.println("bounded load epsilon=" + epsilon
                + " cap=" + hot.capacity()
                + " formula=ceil((1+ε)*(totalLoad+1)/nodes)");
        System.out.println("hot-key acquires=" + requests + " primary=" + primary);
        int used = 0;
        for (String node : hot.nodes()) {
            int load = hot.load(node);
            if (load > 0) {
                used++;
            }
            System.out.println("  " + node + " " + load);
        }
        System.out.println("hot nodes used=" + used
                + " primaryLoad=" + hot.load(primary)
                + " spilled=" + (requests - hot.load(primary)));

        BoundedLoadHashRing<String> spread = bounded(epsilon, weight);
        for (int i = 0; i < requests; i++) {
            spread.acquire("k" + i);
        }
        int max = 0;
        for (String node : spread.nodes()) {
            max = Math.max(max, spread.load(node));
        }
        System.out.println("spread acquires=" + requests
                + " cap=" + spread.capacity()
                + " maxLoad=" + max);
    }

    private static ConsistentHashRing<String> ring(int vnodes) {
        ConsistentHashRing<String> ring = new ConsistentHashRing<>();
        for (int i = 0; i < PHYSICAL; i++) {
            ring.addNode("n" + i, vnodes);
        }
        return ring;
    }

    private static BoundedLoadHashRing<String> bounded(double epsilon, int weight) {
        BoundedLoadHashRing<String> ring = new BoundedLoadHashRing<>(epsilon);
        for (int i = 0; i < PHYSICAL; i++) {
            ring.addNode("n" + i, weight);
        }
        return ring;
    }

    private static List<String> sample(int count) {
        List<String> keys = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            keys.add("k" + i);
        }
        return keys;
    }

    private static String pct(double value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }
}
