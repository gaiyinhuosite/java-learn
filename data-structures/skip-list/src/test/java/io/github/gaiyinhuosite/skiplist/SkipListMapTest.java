package io.github.gaiyinhuosite.skiplist;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Random;
import java.util.TreeMap;
import java.util.random.RandomGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SkipListMapTest {

    @Test
    void navigationMatchesOnFlatAndTallTowers() {
        assertNavigation(new FixedRandom(0.99d));
        assertNavigation(new FixedRandom(0.0d));
    }

    @Test
    void putReplacesAndRemoveDropsTheKey() {
        SkipListMap<Integer, String> map = new SkipListMap<>(new FixedRandom(0.4d));
        assertNull(map.put(1, "a"));
        assertEquals("a", map.put(1, "b"));
        assertEquals("b", map.get(1));
        assertEquals(1, map.size());
        assertEquals("b", map.remove(1));
        assertNull(map.remove(1));
        assertFalse(map.containsKey(1));
        assertTrue(map.isEmpty());
        assertEquals(1, map.height());
        map.checkStructure();
    }

    @Test
    void removingEverythingCollapsesTheHeight() {
        SkipListMap<Integer, String> map = new SkipListMap<>(new Random(1));
        for (int i = 0; i < 100; i++) {
            map.put(i, "v");
        }
        for (int i = 0; i < 100; i++) {
            assertEquals("v", map.remove(i));
        }
        assertTrue(map.isEmpty());
        assertEquals(1, map.height());
        assertThrows(NoSuchElementException.class, map::firstKey);
        assertThrows(NoSuchElementException.class, map::lastKey);
        map.checkStructure();
    }

    @Test
    void towerHeightFollowsTheCoinFlips() {
        SkipListMap<Integer, String> tall = new SkipListMap<>(new FixedRandom(0.0d));
        tall.put(1, "a");
        assertEquals(SkipListMap.MAX_LEVEL, tall.height());

        SkipListMap<Integer, String> flat = new SkipListMap<>(new FixedRandom(0.99d));
        flat.put(1, "a");
        flat.put(2, "b");
        assertEquals(1, flat.height());
        flat.checkStructure();
        tall.checkStructure();
    }

    @Test
    void rejectsNullKeyAndValue() {
        SkipListMap<Integer, String> map = new SkipListMap<>(new FixedRandom(0.99d));
        assertThrows(NullPointerException.class, () -> map.put(null, "a"));
        assertThrows(NullPointerException.class, () -> map.put(1, null));
        assertThrows(NullPointerException.class, () -> map.get(null));
        assertThrows(NullPointerException.class, () -> map.ceilingKey(null));
    }

    @ParameterizedTest
    @ValueSource(longs = {1L, 7L, 42L, 99L, 2024L, 1_000_003L})
    void matchesTreeMap(long seed) {
        RandomGenerator ops = new Random(seed);
        SkipListMap<Integer, String> skip = new SkipListMap<>(new Random(seed ^ 0x5DEECE66DL));
        TreeMap<Integer, String> tree = new TreeMap<>();
        for (int step = 0; step < 2_000; step++) {
            int key = ops.nextInt(-40, 80);
            int roll = ops.nextInt(10);
            if (roll < 5) {
                String value = "v" + ops.nextInt(500);
                assertEquals(tree.put(key, value), skip.put(key, value), "put @" + seed);
            } else if (roll < 7) {
                assertEquals(tree.remove(key), skip.remove(key), "remove @" + seed);
            } else {
                assertEquals(tree.get(key), skip.get(key), "get @" + seed);
            }
            assertEquals(tree.size(), skip.size(), "size @" + seed);
            assertEquals(tree.containsKey(key), skip.containsKey(key));
            assertEquals(tree.ceilingKey(key), skip.ceilingKey(key));
            assertEquals(tree.floorKey(key), skip.floorKey(key));
            assertEquals(tree.higherKey(key), skip.higherKey(key));
            assertEquals(tree.lowerKey(key), skip.lowerKey(key));
            if (tree.isEmpty()) {
                assertThrows(NoSuchElementException.class, skip::firstKey);
                assertThrows(NoSuchElementException.class, skip::lastKey);
            } else {
                assertEquals(tree.firstKey(), skip.firstKey());
                assertEquals(tree.lastKey(), skip.lastKey());
            }
        }
        assertEquals(new ArrayList<>(tree.keySet()), skip.keys());
        assertTrue(skip.height() <= SkipListMap.MAX_LEVEL);
        skip.checkStructure();
    }

    private static void assertNavigation(RandomGenerator random) {
        SkipListMap<Integer, String> map = new SkipListMap<>(random);
        assertTrue(map.isEmpty());
        assertNull(map.ceilingKey(0));
        assertNull(map.floorKey(0));
        map.put(10, "a");
        map.put(20, "b");
        map.put(30, "c");

        assertEquals(10, map.ceilingKey(0));
        assertEquals(20, map.ceilingKey(20));
        assertEquals(30, map.ceilingKey(21));
        assertNull(map.ceilingKey(31));

        assertNull(map.floorKey(9));
        assertEquals(20, map.floorKey(20));
        assertEquals(20, map.floorKey(21));
        assertEquals(30, map.floorKey(40));

        assertEquals(30, map.higherKey(20));
        assertNull(map.higherKey(30));
        assertEquals(10, map.lowerKey(20));
        assertNull(map.lowerKey(10));

        assertEquals(List.of(10, 20, 30), map.keys());
        assertEquals(10, map.firstKey());
        assertEquals(30, map.lastKey());
        map.checkStructure();
    }

    private static final class FixedRandom implements RandomGenerator {
        private final double value;

        FixedRandom(double value) {
            this.value = value;
        }

        @Override
        public long nextLong() {
            return 0L;
        }

        @Override
        public double nextDouble() {
            return value;
        }
    }
}
