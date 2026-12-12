package io.github.gaiyinhuosite.skiplistmap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Random;
import java.util.TreeMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

@Timeout(30)
class ConcurrentSkipListMapLiteTest {

    private static final Pattern THREAD_VALUE = Pattern.compile("t\\d+");

    @Test
    void nullAndInvertedRangeReleaseTheLock() {
        ConcurrentSkipListMapLite<Integer, String> map = new ConcurrentSkipListMapLite<>();
        assertThrows(NullPointerException.class, () -> map.put(null, "a"));
        assertThrows(NullPointerException.class, () -> map.put(1, null));
        assertThrows(NullPointerException.class, () -> map.get(null));
        assertThrows(NullPointerException.class, () -> map.remove(null));
        assertThrows(NullPointerException.class, () -> map.containsKey(null));
        assertThrows(NullPointerException.class, () -> map.subMap(null, true, 1, true));
        assertNull(map.put(1, "a"));
        assertNull(map.put(3, "c"));
        assertThrows(IllegalArgumentException.class, () -> map.subMap(3, true, 1, true));
        assertEquals("a", map.get(1));
        assertEquals(2, map.size());
        map.checkInvariants();
    }

    @Test
    void sameSeedMatchesThePlainMapWhenUpdatesAreSingleThreaded() {
        SkipListMap<Integer, String> plain = new SkipListMap<>(11L);
        ConcurrentSkipListMapLite<Integer, String> wrapped = new ConcurrentSkipListMapLite<>(11L);
        assertNull(wrapped.comparator());
        for (int i = 0; i < 40; i++) {
            assertEquals(plain.put(i, "a"), wrapped.put(i, "a"));
            assertEquals(plain.put(i, "b"), wrapped.put(i, "b"));
        }
        assertNull(plain.remove(-1));
        assertNull(wrapped.remove(-1));
        assertEquals(plain.put(100, "c"), wrapped.put(100, "c"));
        assertEquals(plain.formatLevels(), wrapped.formatLevels());
        assertEquals(plain.levelStats(), wrapped.levelStats());
        assertEquals(plain.height(), wrapped.height());
        wrapped.checkInvariants();
    }

    @Test
    void singleThreadOperationsMatchTreeMap() {
        assertTracks(null, 5L, 400);
        assertTracks(Comparator.reverseOrder(), 9L, 200);
    }

    @Test
    void snapshotIteratorIgnoresLaterWrites() {
        ConcurrentSkipListMapLite<Integer, String> map = new ConcurrentSkipListMapLite<>(1L);
        map.put(1, "a");
        map.put(2, "b");
        Iterator<SkipListMap.Entry<Integer, String>> iterator = map.iterator();
        map.put(3, "c");
        assertEquals("a", map.remove(1));
        List<Integer> keys = new ArrayList<>();
        while (iterator.hasNext()) {
            keys.add(iterator.next().key());
        }
        assertEquals(List.of(1, 2), keys);
        Iterator<SkipListMap.Entry<Integer, String>> again = map.iterator();
        again.next();
        assertThrows(UnsupportedOperationException.class, again::remove);
        assertEquals(2, map.size());
        map.checkInvariants();
    }

    @Test
    void concurrentDisjointPutsAreAllVisibleAndOrdered() throws Exception {
        int threads = 8;
        int perThread = 250;
        ConcurrentSkipListMapLite<Integer, String> map = new ConcurrentSkipListMapLite<>(1L);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        try {
            for (int t = 0; t < threads; t++) {
                int base = t * perThread;
                futures.add(pool.submit(() -> {
                    start.await();
                    for (int i = 0; i < perThread; i++) {
                        int key = base + i;
                        assertNull(map.put(key, "v" + key));
                    }
                    return null;
                }));
            }
            start.countDown();
            finish(pool, futures);
        } finally {
            pool.shutdownNow();
        }
        assertEquals(threads * perThread, map.size());
        int expected = 0;
        for (SkipListMap.Entry<Integer, String> entry : map) {
            assertEquals(expected, entry.key());
            assertEquals("v" + expected, entry.value());
            expected++;
        }
        assertEquals(threads * perThread, expected);
        assertConsistent(map.levelStats());
        map.checkInvariants();
    }

    @Test
    void concurrentRemovesClearDisjointRanges() throws Exception {
        ConcurrentSkipListMapLite<Integer, String> map = new ConcurrentSkipListMapLite<>(2L);
        int total = 1_000;
        for (int i = 0; i < total; i++) {
            map.put(i, "v" + i);
        }
        int threads = 4;
        int perThread = total / threads;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        List<Future<?>> futures = new ArrayList<>();
        try {
            for (int t = 0; t < threads; t++) {
                int base = t * perThread;
                futures.add(pool.submit(() -> {
                    for (int i = 0; i < perThread; i++) {
                        assertEquals("v" + (base + i), map.remove(base + i));
                    }
                    return null;
                }));
            }
            finish(pool, futures);
        } finally {
            pool.shutdownNow();
        }
        assertTrue(map.isEmpty());
        assertEquals(0, map.size());
        assertEquals(1, map.height());
        assertNull(map.firstEntry());
        assertNull(map.lastEntry());
        assertEquals("L1: HEAD\n", map.formatLevels());
        map.checkInvariants();
    }

    @Test
    void concurrentOverwritesKeepAWrittenValue() throws Exception {
        int keys = 40;
        int threads = 8;
        ConcurrentSkipListMapLite<Integer, String> map = new ConcurrentSkipListMapLite<>(3L);
        for (int i = 0; i < keys; i++) {
            map.put(i, "init");
        }
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        try {
            for (int t = 0; t < threads; t++) {
                int id = t;
                futures.add(pool.submit(() -> {
                    start.await();
                    for (int i = 0; i < keys; i++) {
                        map.put(i, "t" + id);
                    }
                    return null;
                }));
            }
            start.countDown();
            finish(pool, futures);
        } finally {
            pool.shutdownNow();
        }
        assertEquals(keys, map.size());
        for (int i = 0; i < keys; i++) {
            String value = map.get(i);
            assertNotNull(value);
            assertTrue(THREAD_VALUE.matcher(value).matches(), value);
        }
        map.checkInvariants();
        assertConsistent(map.levelStats());
    }

    @Test
    void readersSeeOrderedSnapshotsWhileWritersRun() throws Exception {
        ConcurrentSkipListMapLite<Integer, String> map = new ConcurrentSkipListMapLite<>(4L);
        for (int i = 0; i < 100; i++) {
            map.put(i, "v" + i);
        }
        int readers = 4;
        ExecutorService pool = Executors.newFixedThreadPool(readers + 2);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        try {
            for (int t = 0; t < 2; t++) {
                int id = t;
                futures.add(pool.submit(() -> {
                    start.await();
                    for (int i = 0; i < 1_000; i++) {
                        int key = (id * 50 + i) % 100;
                        map.put(key, "w" + id + "-" + i);
                        if (i % 7 == 0) {
                            map.remove(key);
                        }
                    }
                    return null;
                }));
            }
            for (int t = 0; t < readers; t++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    for (int i = 0; i < 200; i++) {
                        Integer previous = null;
                        for (SkipListMap.Entry<Integer, String> entry : map) {
                            assertNotNull(entry.key());
                            assertNotNull(entry.value());
                            if (previous != null) {
                                assertTrue(previous < entry.key());
                            }
                            previous = entry.key();
                        }
                        List<SkipListMap.Entry<Integer, String>> range = map.subMap(10, true, 20, false);
                        Integer rangePrevious = null;
                        for (SkipListMap.Entry<Integer, String> entry : range) {
                            assertTrue(entry.key() >= 10 && entry.key() < 20);
                            if (rangePrevious != null) {
                                assertTrue(rangePrevious < entry.key());
                            }
                            rangePrevious = entry.key();
                        }
                        map.floorEntry(15);
                        map.ceilingEntry(15);
                        map.lowerEntry(15);
                        map.higherEntry(15);
                        map.firstEntry();
                        map.lastEntry();
                        assertConsistent(map.levelStats());
                    }
                    return null;
                }));
            }
            start.countDown();
            finish(pool, futures);
        } finally {
            pool.shutdownNow();
        }
        map.checkInvariants();
        assertConsistent(map.levelStats());
        int previous = Integer.MIN_VALUE;
        int seen = 0;
        for (SkipListMap.Entry<Integer, String> entry : map) {
            assertTrue(entry.key() > previous);
            assertEquals(entry.value(), map.get(entry.key()));
            previous = entry.key();
            seen++;
        }
        assertEquals(seen, map.size());
    }

    @Test
    void mixedReadWriteStressStaysSorted() throws Exception {
        int threads = 8;
        int ops = 1_500;
        ConcurrentSkipListMapLite<Integer, String> map = new ConcurrentSkipListMapLite<>(99L);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        try {
            for (int t = 0; t < threads; t++) {
                int id = t;
                futures.add(pool.submit(() -> {
                    start.await();
                    Random random = new Random(99L + id);
                    for (int i = 0; i < ops; i++) {
                        int key = random.nextInt(150);
                        int roll = random.nextInt(10);
                        if (roll < 4) {
                            map.put(key, "t" + id + "-" + i);
                        } else if (roll < 6) {
                            map.remove(key);
                        } else if (roll == 6) {
                            map.get(key);
                            map.containsKey(key);
                            map.floorEntry(key);
                            map.ceilingEntry(key);
                            map.lowerEntry(key);
                            map.higherEntry(key);
                        } else if (roll == 7) {
                            int other = random.nextInt(150);
                            int lo = Math.min(key, other);
                            int hi = Math.max(key, other);
                            boolean fromInclusive = random.nextBoolean();
                            boolean toInclusive = random.nextBoolean();
                            Integer previous = null;
                            for (SkipListMap.Entry<Integer, String> entry
                                    : map.subMap(lo, fromInclusive, hi, toInclusive)) {
                                assertTrue(entry.key() > lo || (entry.key() == lo && fromInclusive));
                                assertTrue(entry.key() < hi || (entry.key() == hi && toInclusive));
                                if (previous != null) {
                                    assertTrue(previous < entry.key());
                                }
                                previous = entry.key();
                            }
                        } else if (roll == 8) {
                            Integer previous = null;
                            int guard = 0;
                            for (SkipListMap.Entry<Integer, String> entry : map) {
                                if (previous != null) {
                                    assertTrue(previous < entry.key());
                                }
                                previous = entry.key();
                                guard++;
                                if (guard > 10_000) {
                                    throw new AssertionError("iterator ran away");
                                }
                            }
                            assertConsistent(map.levelStats());
                        } else if (random.nextInt(30) == 0) {
                            map.clear();
                        } else {
                            map.firstEntry();
                            map.lastEntry();
                            map.size();
                            map.isEmpty();
                        }
                        if (i % 250 == 0) {
                            map.checkInvariants();
                        }
                    }
                    return null;
                }));
            }
            start.countDown();
            finish(pool, futures);
        } finally {
            pool.shutdownNow();
        }
        map.checkInvariants();
        assertConsistent(map.levelStats());
        TreeMap<Integer, String> tree = new TreeMap<>();
        for (SkipListMap.Entry<Integer, String> entry : map) {
            assertNull(tree.put(entry.key(), entry.value()));
        }
        assertEquals(tree.size(), map.size());
        assertEquals(tree.isEmpty(), map.isEmpty());
        for (Integer key : tree.keySet()) {
            assertEquals(tree.get(key), map.get(key));
            assertEquals(tree.floorEntry(key).getKey(), map.floorEntry(key).key());
            assertEquals(tree.ceilingEntry(key).getKey(), map.ceilingEntry(key).key());
        }
        assertFalse(map.containsKey(10_000));
    }

    private static void assertTracks(Comparator<Integer> comparator, long seed, int steps) {
        Random random = new Random(seed);
        ConcurrentSkipListMapLite<Integer, String> skip =
                new ConcurrentSkipListMapLite<>(comparator, new Random(seed ^ 0x5DEECE66DL));
        TreeMap<Integer, String> tree = comparator == null ? new TreeMap<>() : new TreeMap<>(comparator);
        for (int step = 0; step < steps; step++) {
            String at = "seed " + seed + " step " + step;
            int key = random.nextInt(-30, 50);
            int roll = random.nextInt(10);
            if (roll < 5) {
                String value = "v" + random.nextInt(100);
                assertEquals(tree.put(key, value), skip.put(key, value), at);
            } else if (roll < 7) {
                assertEquals(tree.remove(key), skip.remove(key), at);
            } else if (roll == 9) {
                tree.clear();
                skip.clear();
            }
            assertEquals(tree.size(), skip.size(), at);
            assertEquals(tree.get(key), skip.get(key), at);
            assertEquals(tree.containsKey(key), skip.containsKey(key), at);
            assertSameEntry(tree.firstEntry(), skip.firstEntry(), at);
            assertSameEntry(tree.lastEntry(), skip.lastEntry(), at);
            assertSameEntry(tree.floorEntry(key), skip.floorEntry(key), at);
            assertSameEntry(tree.ceilingEntry(key), skip.ceilingEntry(key), at);
            assertSameEntry(tree.lowerEntry(key), skip.lowerEntry(key), at);
            assertSameEntry(tree.higherEntry(key), skip.higherEntry(key), at);
            int other = random.nextInt(-30, 50);
            assertSubMap(skip, tree, key, random.nextBoolean(), other, random.nextBoolean(), at);
        }
        List<SkipListMap.Entry<Integer, String>> actual = new ArrayList<>();
        for (SkipListMap.Entry<Integer, String> entry : skip) {
            actual.add(entry);
        }
        List<SkipListMap.Entry<Integer, String>> expected = new ArrayList<>();
        for (Map.Entry<Integer, String> entry : tree.entrySet()) {
            expected.add(new SkipListMap.Entry<>(entry.getKey(), entry.getValue()));
        }
        assertEquals(expected, actual);
        skip.checkInvariants();
        assertConsistent(skip.levelStats());
        assertEquals(tree.size(), skip.levelStats().size());
    }

    private static void assertSubMap(
            ConcurrentSkipListMapLite<Integer, String> skip,
            NavigableMap<Integer, String> tree,
            int from,
            boolean fromInclusive,
            int to,
            boolean toInclusive,
            String at) {
        List<SkipListMap.Entry<Integer, String>> actual;
        try {
            actual = skip.subMap(from, fromInclusive, to, toInclusive);
        } catch (IllegalArgumentException ex) {
            assertThrows(
                    IllegalArgumentException.class,
                    () -> tree.subMap(from, fromInclusive, to, toInclusive),
                    at);
            return;
        }
        List<SkipListMap.Entry<Integer, String>> expected = new ArrayList<>();
        for (Map.Entry<Integer, String> entry : tree.subMap(from, fromInclusive, to, toInclusive).entrySet()) {
            expected.add(new SkipListMap.Entry<>(entry.getKey(), entry.getValue()));
        }
        assertEquals(expected, actual, at);
    }

    private static void assertSameEntry(Map.Entry<Integer, String> expected, SkipListMap.Entry<Integer, String> actual, String at) {
        if (expected == null) {
            assertNull(actual, at);
            return;
        }
        assertNotNull(actual, at);
        assertEquals(expected.getKey(), actual.key(), at);
        assertEquals(expected.getValue(), actual.value(), at);
    }

    private static void assertConsistent(LevelStats stats) {
        int total = 0;
        long weighted = 0L;
        int previous = Integer.MAX_VALUE;
        for (int level = 1; level <= stats.maxLevel(); level++) {
            int reaching = stats.reaching(level);
            assertTrue(reaching <= previous, stats.toString());
            previous = reaching;
            total += stats.count(level);
            weighted += (long) level * stats.count(level);
        }
        assertEquals(stats.size(), total, stats.toString());
        assertEquals(stats.size(), stats.reaching(1), stats.toString());
        double expectedAverage = stats.size() == 0 ? 0.0d : (double) weighted / stats.size();
        assertEquals(
                Double.doubleToLongBits(expectedAverage),
                Double.doubleToLongBits(stats.averageHeight()),
                stats.toString());
    }

    private static void finish(ExecutorService pool, List<Future<?>> futures) throws Exception {
        for (Future<?> future : futures) {
            future.get(20, TimeUnit.SECONDS);
        }
        pool.shutdown();
    }
}
