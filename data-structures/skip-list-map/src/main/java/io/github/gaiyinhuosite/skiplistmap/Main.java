package io.github.gaiyinhuosite.skiplistmap;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Prints a small skip-list picture, a couple of ranges, a rough timing comparison against
 * {@link TreeMap}, and a disjoint multi-threaded insert.
 *
 * <p>The picture and the ranges are fixed by the seed. The millisecond lines move with the machine.
 */
public final class Main {

    private static final long SEED = 42L;
    private static final int DEMO_LAST = 16;
    private static final int WARMUP_KEYS = 2_000;
    private static final int BENCH_KEYS = 20_000;
    private static final int RANGE_FROM = 5_000;
    private static final int RANGE_TO = 15_000;

    private Main() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 0) {
            throw new IllegalArgumentException("usage: Main");
        }
        showStructure();
        compareWithTreeMap();
        showConcurrent();
    }

    private static void showStructure() {
        SkipListMap<Integer, String> map = new SkipListMap<>(SEED);
        for (int key = 1; key <= DEMO_LAST; key++) {
            map.put(Integer.valueOf(key), "v" + key);
        }
        map.checkInvariants();
        System.out.println("structure seed=" + SEED + " size=" + map.size() + " height=" + map.height());
        System.out.print(map.formatLevels());
        System.out.println("stats " + map.levelStats());
        System.out.println("navigation");
        System.out.println("first " + text(map.firstEntry()));
        System.out.println("last " + text(map.lastEntry()));
        System.out.println("floor(8) " + text(map.floorEntry(Integer.valueOf(8))));
        System.out.println("ceiling(8) " + text(map.ceilingEntry(Integer.valueOf(8))));
        System.out.println("lower(8) " + text(map.lowerEntry(Integer.valueOf(8))));
        System.out.println("higher(8) " + text(map.higherEntry(Integer.valueOf(8))));
        System.out.println("floor(0) " + text(map.floorEntry(Integer.valueOf(0))));
        System.out.println("ceiling(17) " + text(map.ceilingEntry(Integer.valueOf(17))));
        System.out.println("lower(1) " + text(map.lowerEntry(Integer.valueOf(1))));
        System.out.println("higher(16) " + text(map.higherEntry(Integer.valueOf(16))));
        System.out.println("subMap [4, 8)");
        for (SkipListMap.Entry<Integer, String> entry : map.subMap(Integer.valueOf(4), true, Integer.valueOf(8), false)) {
            System.out.println(text(entry));
        }
        System.out.println("subMap (4, 8]");
        for (SkipListMap.Entry<Integer, String> entry : map.subMap(Integer.valueOf(4), false, Integer.valueOf(8), true)) {
            System.out.println(text(entry));
        }
    }

    private static void compareWithTreeMap() {
        SkipListMap<Integer, String> warmupSkip = new SkipListMap<>(SEED);
        TreeMap<Integer, String> warmupTree = new TreeMap<>();
        for (int key = 0; key < WARMUP_KEYS; key++) {
            String value = "v" + key;
            warmupSkip.put(Integer.valueOf(key), value);
            warmupTree.put(Integer.valueOf(key), value);
        }

        Integer[] keys = new Integer[BENCH_KEYS];
        for (int key = 0; key < BENCH_KEYS; key++) {
            keys[key] = Integer.valueOf(key);
        }
        Random random = new Random(1L);
        for (int i = keys.length - 1; i > 0; i--) {
            int swap = random.nextInt(i + 1);
            Integer tmp = keys[i];
            keys[i] = keys[swap];
            keys[swap] = tmp;
        }

        SkipListMap<Integer, String> skip = new SkipListMap<>(SEED);
        TreeMap<Integer, String> tree = new TreeMap<>();
        long skipPut = timePuts(skip, keys);
        long treePut = timePuts(tree, keys);
        long skipGet = timeGets(skip, keys);
        long treeGet = timeGets(tree, keys);

        long start = System.nanoTime();
        int skipHits = skip.subMap(Integer.valueOf(RANGE_FROM), true, Integer.valueOf(RANGE_TO), false).size();
        long skipRange = System.nanoTime() - start;
        start = System.nanoTime();
        int treeHits = List.copyOf(tree.subMap(Integer.valueOf(RANGE_FROM), true, Integer.valueOf(RANGE_TO), false).values()).size();
        long treeRange = System.nanoTime() - start;
        if (skipHits != RANGE_TO - RANGE_FROM || treeHits != skipHits) {
            throw new IllegalStateException("range hits skip=" + skipHits + " tree=" + treeHits);
        }
        for (Integer key : keys) {
            String value = "v" + key;
            if (!value.equals(skip.get(key)) || !value.equals(tree.get(key))) {
                throw new IllegalStateException("mismatch " + key);
            }
        }
        skip.checkInvariants();

        System.out.println("compare keys=" + BENCH_KEYS
                + " warmup=" + WARMUP_KEYS
                + " range=[" + RANGE_FROM + ", " + RANGE_TO + ")"
                + " hits=" + skipHits);
        System.out.println("skip put " + millis(skipPut) + " ms");
        System.out.println("tree put " + millis(treePut) + " ms");
        System.out.println("skip get " + millis(skipGet) + " ms");
        System.out.println("tree get " + millis(treeGet) + " ms");
        System.out.println("skip subMap " + millis(skipRange) + " ms hits=" + skipHits);
        System.out.println("tree subMap " + millis(treeRange) + " ms hits=" + treeHits);
    }

    private static void showConcurrent() throws Exception {
        int threads = 4;
        int perThread = 100;
        ConcurrentSkipListMapLite<Integer, String> map = new ConcurrentSkipListMapLite<>(SEED);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<?>> futures = new ArrayList<>();
            for (int t = 0; t < threads; t++) {
                int base = t * perThread;
                futures.add(pool.submit(() -> {
                    for (int i = 0; i < perThread; i++) {
                        int key = base + i;
                        map.put(Integer.valueOf(key), "v" + key);
                    }
                    return null;
                }));
            }
            for (Future<?> future : futures) {
                future.get();
            }
        } finally {
            pool.shutdownNow();
        }
        map.checkInvariants();
        if (map.size() != threads * perThread) {
            throw new IllegalStateException("concurrent size " + map.size());
        }
        System.out.println("concurrent writers=" + threads
                + " keysEach=" + perThread
                + " size=" + map.size()
                + " get(0)=" + map.get(Integer.valueOf(0))
                + " get(399)=" + map.get(Integer.valueOf(399)));
    }

    private static long timePuts(SkipListMap<Integer, String> map, Integer[] keys) {
        long start = System.nanoTime();
        for (Integer key : keys) {
            map.put(key, "v" + key);
        }
        return System.nanoTime() - start;
    }

    private static long timePuts(TreeMap<Integer, String> map, Integer[] keys) {
        long start = System.nanoTime();
        for (Integer key : keys) {
            map.put(key, "v" + key);
        }
        return System.nanoTime() - start;
    }

    private static long timeGets(SkipListMap<Integer, String> map, Integer[] keys) {
        long start = System.nanoTime();
        for (Integer key : keys) {
            if (map.get(key) == null) {
                throw new IllegalStateException("missing " + key);
            }
        }
        return System.nanoTime() - start;
    }

    private static long timeGets(TreeMap<Integer, String> map, Integer[] keys) {
        long start = System.nanoTime();
        for (Integer key : keys) {
            if (map.get(key) == null) {
                throw new IllegalStateException("missing " + key);
            }
        }
        return System.nanoTime() - start;
    }

    private static String text(SkipListMap.Entry<Integer, String> entry) {
        return entry == null ? "null" : entry.key() + "=" + entry.value();
    }

    private static String millis(long nanos) {
        return String.format(Locale.ROOT, "%.3f", nanos / 1_000_000.0d);
    }
}
