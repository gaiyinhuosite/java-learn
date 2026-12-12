package io.github.gaiyinhuosite.skiplistmap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.ConcurrentModificationException;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.NoSuchElementException;
import java.util.Random;
import java.util.TreeMap;
import java.util.random.RandomGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@Timeout(60)
class SkipListMapTest {

    @Test
    void emptyMapReportsNullNavigationAndASingleEmptyLane() {
        SkipListMap<Integer, String> map = natural(new FixedRandom(0.99d));
        assertTrue(map.isEmpty());
        assertEquals(0, map.size());
        assertEquals(1, map.height());
        assertNull(map.comparator());
        assertNull(map.firstEntry());
        assertNull(map.lastEntry());
        assertNull(map.floorEntry(0));
        assertNull(map.ceilingEntry(0));
        assertNull(map.lowerEntry(0));
        assertNull(map.higherEntry(0));
        assertFalse(map.containsKey(0));
        assertNull(map.get(0));
        assertNull(map.remove(0));
        assertTrue(map.subMap(1, true, 2, false).isEmpty());
        assertFalse(map.iterator().hasNext());
        assertThrows(NoSuchElementException.class, () -> map.iterator().next());
        assertEquals("L1: HEAD\n", map.formatLevels());
        assertHealthy(map, "empty");
        map.clear();
        assertHealthy(map, "clear empty");
    }

    @Test
    void singleElementNavigation() {
        SkipListMap<Integer, String> map = natural(new FixedRandom(0.99d));
        assertNull(map.put(10, "a"));
        assertEquals(1, map.size());
        assertFalse(map.isEmpty());
        assertEquals(entry(10, "a"), map.firstEntry());
        assertEquals(entry(10, "a"), map.lastEntry());
        assertEquals(entry(10, "a"), map.floorEntry(10));
        assertEquals(entry(10, "a"), map.floorEntry(11));
        assertNull(map.floorEntry(9));
        assertEquals(entry(10, "a"), map.ceilingEntry(10));
        assertEquals(entry(10, "a"), map.ceilingEntry(9));
        assertNull(map.ceilingEntry(11));
        assertNull(map.lowerEntry(10));
        assertEquals(entry(10, "a"), map.lowerEntry(11));
        assertNull(map.higherEntry(10));
        assertEquals(entry(10, "a"), map.higherEntry(9));
        assertEquals(List.of(entry(10, "a")), map.subMap(10, true, 10, true));
        assertTrue(map.subMap(10, false, 10, true).isEmpty());
        assertEquals("L1: HEAD -> 10\n", map.formatLevels());
        assertHealthy(map, "single");
    }

    @Test
    void putReplacesValueWithoutGrowingANewTower() {
        SkipListMap<Integer, String> map = natural(new FixedRandom(0.4d));
        assertNull(map.put(1, "a"));
        assertNull(map.put(2, "b"));
        String levels = map.formatLevels();
        LevelStats stats = map.levelStats();
        assertEquals("a", map.put(1, "c"));
        assertEquals("c", map.get(1));
        assertEquals(2, map.size());
        assertTrue(map.containsKey(1));
        assertEquals(levels, map.formatLevels());
        assertEquals(stats, map.levelStats());
        assertEquals("b", map.remove(2));
        assertNull(map.remove(2));
        assertFalse(map.containsKey(2));
        assertEquals(1, map.size());
        assertHealthy(map, "replace");
    }

    @Test
    void flatLanesAndMaxTowersFollowTheCoin() {
        SkipListMap<Integer, String> flat = natural(new FixedRandom(0.99d));
        flat.put(2, "b");
        flat.put(1, "a");
        flat.put(3, "c");
        assertEquals(1, flat.height());
        assertEquals("L1: HEAD -> 1 -> 2 -> 3\n", flat.formatLevels());
        assertEquals("b", flat.remove(2));
        assertEquals("L1: HEAD -> 1 -> 3\n", flat.formatLevels());
        assertHealthy(flat, "flat");

        SkipListMap<Integer, String> tall = natural(new FixedRandom(0.0d));
        tall.put(7, "a");
        tall.put(8, "b");
        assertEquals(SkipListMap.MAX_LEVEL, tall.height());
        String picture = tall.formatLevels();
        assertEquals(SkipListMap.MAX_LEVEL, picture.lines().count());
        assertTrue(picture.startsWith("L" + SkipListMap.MAX_LEVEL + ": HEAD -> 7 -> 8\n"));
        assertTrue(picture.endsWith("L1: HEAD -> 7 -> 8\n"));
        LevelStats stats = tall.levelStats();
        assertEquals(2, stats.count(SkipListMap.MAX_LEVEL));
        assertEquals(0, stats.count(1));
        assertEquals(2, stats.reaching(SkipListMap.MAX_LEVEL));
        assertEquals((double) SkipListMap.MAX_LEVEL, stats.averageHeight(), 0.0d);
        assertHealthy(tall, "tall");
    }

    @Test
    void shorterNodeInsertedBeforeATallerNodeStaysOnTheBottomLane() {
        SkipListMap<Integer, String> map = natural(new ScriptedRandom(0.0d, 0.99d));
        map.put(2, "b");
        map.put(1, "a");
        assertEquals("L2: HEAD -> 2\nL1: HEAD -> 1 -> 2\n", map.formatLevels());
        assertEquals("a", map.remove(1));
        assertEquals("L2: HEAD -> 2\nL1: HEAD -> 2\n", map.formatLevels());
        assertEquals("b", map.remove(2));
        assertEquals(1, map.height());
        assertEquals("L1: HEAD\n", map.formatLevels());
        assertHealthy(map, "removed tall");
    }

    @Test
    void removingTheTallestNodeDropsTheHeight() {
        SkipListMap<Integer, String> map = natural(new ScriptedRandom(0.0d, 0.99d));
        map.put(1, "a");
        map.put(3, "c");
        map.put(2, "b");
        assertEquals("L2: HEAD -> 1\nL1: HEAD -> 1 -> 2 -> 3\n", map.formatLevels());
        assertEquals("a", map.remove(1));
        assertEquals(1, map.height());
        assertEquals("L1: HEAD -> 2 -> 3\n", map.formatLevels());
        assertHealthy(map, "drop height");
    }

    @Test
    void removeFirstLastAndMiddle() {
        SkipListMap<Integer, String> map = natural(new FixedRandom(0.99d));
        map.put(1, "a");
        map.put(2, "b");
        map.put(3, "c");
        map.put(4, "d");
        assertEquals("a", map.remove(1));
        assertEquals(entry(2, "b"), map.firstEntry());
        assertEquals("d", map.remove(4));
        assertEquals(entry(3, "c"), map.lastEntry());
        assertEquals("b", map.remove(2));
        assertEquals(List.of(entry(3, "c")), entries(map));
        assertHealthy(map, "ends");
    }

    @Test
    void removingEverythingCollapsesTheHeight() {
        SkipListMap<Integer, String> map = new SkipListMap<>(1L);
        for (int i = 0; i < 100; i++) {
            map.put(i, "v");
        }
        for (int i = 99; i >= 0; i--) {
            assertEquals("v", map.remove(i));
        }
        assertTrue(map.isEmpty());
        assertEquals(1, map.height());
        assertNull(map.firstEntry());
        assertNull(map.lastEntry());
        assertHealthy(map, "cleared by remove");
    }

    @Test
    void descendingInsertsStaySorted() {
        SkipListMap<Integer, String> map = new SkipListMap<>(7L);
        for (int i = 20; i >= 0; i--) {
            map.put(i, "v" + i);
        }
        assertEquals(0, map.firstEntry().key());
        assertEquals(20, map.lastEntry().key());
        List<Integer> keys = new ArrayList<>();
        for (SkipListMap.Entry<Integer, String> entry : map) {
            keys.add(entry.key());
        }
        List<Integer> expected = new ArrayList<>();
        for (int i = 0; i <= 20; i++) {
            expected.add(i);
        }
        assertEquals(expected, keys);
        assertHealthy(map, "descending");
    }

    @Test
    void clearDropsEntriesAndCanBeReused() {
        SkipListMap<Integer, String> map = new SkipListMap<>(3L);
        map.put(1, "a");
        map.put(2, "b");
        Iterator<SkipListMap.Entry<Integer, String>> iterator = map.iterator();
        map.clear();
        assertThrows(ConcurrentModificationException.class, iterator::hasNext);
        assertTrue(map.isEmpty());
        assertEquals(1, map.height());
        assertNull(map.get(1));
        assertNull(map.put(5, "e"));
        assertEquals("e", map.get(5));
        assertHealthy(map, "reuse");

        SkipListMap<Integer, String> empty = new SkipListMap<>();
        Iterator<SkipListMap.Entry<Integer, String>> done = empty.iterator();
        empty.clear();
        assertFalse(done.hasNext());
    }

    @Test
    void rejectsNullsAndNonComparableKeys() {
        SkipListMap<Integer, String> map = natural(new FixedRandom(0.99d));
        assertThrows(NullPointerException.class, () -> map.put(null, "a"));
        assertThrows(NullPointerException.class, () -> map.put(1, null));
        assertThrows(NullPointerException.class, () -> map.get(null));
        assertThrows(NullPointerException.class, () -> map.remove(null));
        assertThrows(NullPointerException.class, () -> map.containsKey(null));
        assertThrows(NullPointerException.class, () -> map.floorEntry(null));
        assertThrows(NullPointerException.class, () -> map.ceilingEntry(null));
        assertThrows(NullPointerException.class, () -> map.lowerEntry(null));
        assertThrows(NullPointerException.class, () -> map.higherEntry(null));
        assertThrows(NullPointerException.class, () -> map.subMap(null, true, 1, true));
        assertThrows(NullPointerException.class, () -> map.subMap(1, true, null, true));
        assertNull(map.put(1, "a"));
        assertEquals("a", map.get(1));

        assertThrows(NullPointerException.class, () -> new SkipListMap.Entry<Integer, String>(null, "a"));
        assertThrows(NullPointerException.class, () -> new SkipListMap.Entry<Integer, String>(1, null));
        assertThrows(
                NullPointerException.class,
                () -> new SkipListMap<Integer, String>(Comparator.naturalOrder(), (RandomGenerator) null));
        SkipListMap<Object, String> raw = new SkipListMap<>();
        assertNull(raw.put(new Object(), "a"));
        assertThrows(ClassCastException.class, () -> raw.put(new Object(), "b"));
        assertThrows(ClassCastException.class, () -> raw.get(new Object()));
    }

    @Test
    void subMapHonorsOpenAndClosedEnds() {
        SkipListMap<Integer, String> map = natural(new FixedRandom(0.99d));
        map.put(1, "a");
        map.put(3, "c");
        map.put(5, "e");
        map.put(7, "g");
        map.put(9, "i");
        assertEquals(List.of(entry(3, "c"), entry(5, "e"), entry(7, "g")), map.subMap(3, true, 7, true));
        assertEquals(List.of(entry(5, "e")), map.subMap(3, false, 7, false));
        assertEquals(List.of(entry(3, "c"), entry(5, "e")), map.subMap(3, true, 7, false));
        assertEquals(List.of(entry(5, "e"), entry(7, "g")), map.subMap(3, false, 7, true));
        assertEquals(List.of(entry(5, "e")), map.subMap(5, true, 5, true));
        assertTrue(map.subMap(5, false, 5, true).isEmpty());
        assertTrue(map.subMap(5, true, 5, false).isEmpty());
        assertTrue(map.subMap(5, false, 5, false).isEmpty());
        assertTrue(map.subMap(4, true, 4, true).isEmpty());
        assertEquals(List.of(entry(7, "g")), map.subMap(6, true, 8, false));
        assertTrue(map.subMap(6, false, 7, false).isEmpty());
        assertEquals(entries(map), map.subMap(0, true, 100, true));
        assertEquals(entries(map), map.subMap(1, true, 9, true));
        assertTrue(map.subMap(10, true, 12, true).isEmpty());
        assertTrue(map.subMap(-5, false, 1, false).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> map.subMap(9, true, 1, true));
        assertThrows(IllegalArgumentException.class, () -> map.subMap(4, false, 2, true));
        List<SkipListMap.Entry<Integer, String>> snapshot = map.subMap(3, true, 7, true);
        assertEquals("c", map.remove(3));
        assertEquals(List.of(entry(3, "c"), entry(5, "e"), entry(7, "g")), snapshot);
        assertNull(map.get(3));
        assertThrows(UnsupportedOperationException.class, () -> snapshot.add(entry(4, "d")));
        assertHealthy(map, "range");
    }

    @Test
    void returnedEntryKeepsTheValueFromThatCall() {
        SkipListMap<Integer, String> map = natural(new FixedRandom(0.99d));
        map.put(1, "old");
        SkipListMap.Entry<Integer, String> entry = map.floorEntry(1);
        assertEquals("old", map.put(1, "new"));
        assertEquals("old", entry.value());
        assertEquals("new", map.get(1));
    }

    @Test
    void iteratorRemovesFailsFastAndRejectsASecondRemove() {
        SkipListMap<Integer, String> map = new SkipListMap<>(4L);
        for (int i = 0; i < 10; i++) {
            map.put(i, "v" + i);
        }
        Iterator<SkipListMap.Entry<Integer, String>> iterator = map.iterator();
        assertThrows(IllegalStateException.class, iterator::remove);
        while (iterator.hasNext()) {
            SkipListMap.Entry<Integer, String> entry = iterator.next();
            if (entry.key() % 2 == 0) {
                iterator.remove();
            }
        }
        assertThrows(NoSuchElementException.class, iterator::next);
        assertEquals(5, map.size());
        for (int i = 0; i < 10; i++) {
            if (i % 2 == 0) {
                assertNull(map.get(i));
            } else {
                assertEquals("v" + i, map.get(i));
            }
        }
        assertHealthy(map, "iterator remove");

        Iterator<SkipListMap.Entry<Integer, String>> once = map.iterator();
        once.next();
        once.remove();
        assertThrows(IllegalStateException.class, once::remove);

        Iterator<SkipListMap.Entry<Integer, String>> left = map.iterator();
        Iterator<SkipListMap.Entry<Integer, String>> right = map.iterator();
        left.next();
        left.remove();
        assertThrows(ConcurrentModificationException.class, right::next);

        Iterator<SkipListMap.Entry<Integer, String>> stale = map.iterator();
        map.put(100, "x");
        assertThrows(ConcurrentModificationException.class, stale::hasNext);

        map.put(1, "still");
        Iterator<SkipListMap.Entry<Integer, String>> live = map.iterator();
        assertNull(map.remove(999));
        assertTrue(live.hasNext());
        map.put(1, "changed");
        assertThrows(ConcurrentModificationException.class, live::next);
    }

    @Test
    void sameSeedRebuildsTheSameTowersAndOverwritesDoNotDraw() {
        SkipListMap<Integer, String> left = new SkipListMap<>(42L);
        SkipListMap<Integer, String> right = new SkipListMap<>(42L);
        for (int i = 0; i < 50; i++) {
            left.put(i, "v");
            right.put(i, "v");
        }
        assertEquals(left.formatLevels(), right.formatLevels());
        assertEquals(left.levelStats(), right.levelStats());

        SkipListMap<Integer, String> withOverwrite = new SkipListMap<>(42L);
        withOverwrite.put(0, "a");
        withOverwrite.put(0, "b");
        withOverwrite.remove(-1);
        for (int i = 1; i < 50; i++) {
            withOverwrite.put(i, "v");
        }
        SkipListMap<Integer, String> direct = new SkipListMap<>(42L);
        for (int i = 0; i < 50; i++) {
            direct.put(i, "v");
        }
        assertEquals(direct.formatLevels(), withOverwrite.formatLevels());
        assertEquals("b", withOverwrite.get(0));
    }

    @Test
    void caseInsensitiveComparatorKeepsTheOriginalKey() {
        Comparator<String> comparator = String.CASE_INSENSITIVE_ORDER;
        SkipListMap<String, Integer> map = new SkipListMap<>(comparator, 3L);
        TreeMap<String, Integer> tree = new TreeMap<>(comparator);
        assertSame(comparator, map.comparator());
        assertEquals(tree.put("A", 1), map.put("A", 1));
        assertEquals(tree.put("a", 2), map.put("a", 2));
        assertEquals(tree.put("b", 3), map.put("b", 3));
        assertEquals(2, tree.size());
        assertEquals(tree.size(), map.size());
        assertEquals(tree.firstKey(), map.firstEntry().key());
        assertEquals(tree.get("B"), map.get("B"));
        assertEquals(tree.get("A"), map.get("a"));
        assertEquals(List.of(new SkipListMap.Entry<>("A", 2)), map.subMap("a", true, "A", true));
        assertHealthy(map, "ignore case");
    }

    @Test
    void lengthThenTextComparatorMatchesTreeMap() {
        Comparator<String> comparator = Comparator.comparingInt(String::length)
                .thenComparing(Comparator.naturalOrder());
        SkipListMap<String, String> map = new SkipListMap<>(comparator, 8L);
        TreeMap<String, String> tree = new TreeMap<>(comparator);
        for (String key : List.of("bb", "a", "ccc", "aa", "b", "")) {
            assertEquals(tree.put(key, key), map.put(key, key));
        }
        for (String probe : List.of("", "a", "aaa", "bb", "dddd", "z")) {
            assertSameEntry(tree.floorEntry(probe), map.floorEntry(probe), probe);
            assertSameEntry(tree.ceilingEntry(probe), map.ceilingEntry(probe), probe);
            assertSameEntry(tree.lowerEntry(probe), map.lowerEntry(probe), probe);
            assertSameEntry(tree.higherEntry(probe), map.higherEntry(probe), probe);
        }
        assertEquals(entriesOf(tree), entries(map));
        assertEquals(range(tree, "b", true, "ccc", false), map.subMap("b", true, "ccc", false));
        assertHealthy(map, "length");
    }

    @Test
    void integerExtremesStayInOrder() {
        SkipListMap<Integer, String> map = natural(new FixedRandom(0.99d));
        map.put(Integer.MIN_VALUE, "min");
        map.put(-1, "n");
        map.put(0, "z");
        map.put(1, "p");
        map.put(Integer.MAX_VALUE, "max");
        assertEquals(Integer.MIN_VALUE, map.firstEntry().key());
        assertEquals(Integer.MAX_VALUE, map.lastEntry().key());
        assertEquals(Integer.MIN_VALUE, map.lowerEntry(-1).key());
        assertEquals(Integer.MAX_VALUE, map.higherEntry(1).key());
        assertEquals(0, map.floorEntry(0).key());
        assertHealthy(map, "extremes");
    }

    @Test
    void levelStatsMatchTheTowers() {
        SkipListMap<Integer, String> empty = new SkipListMap<>(1L);
        LevelStats emptyStats = empty.levelStats();
        assertEquals(0, emptyStats.size());
        assertEquals(1, emptyStats.height());
        assertEquals(SkipListMap.MAX_LEVEL, emptyStats.maxLevel());
        assertEquals(0.0d, emptyStats.averageHeight(), 0.0d);
        assertEquals(0, emptyStats.count(1));
        assertThrows(IllegalArgumentException.class, () -> emptyStats.count(0));
        assertThrows(IllegalArgumentException.class, () -> emptyStats.count(emptyStats.maxLevel() + 1));
        assertThrows(IllegalArgumentException.class, () -> emptyStats.reaching(0));
        assertThrows(IllegalArgumentException.class, () -> emptyStats.reaching(-1));

        SkipListMap<Integer, String> map = new SkipListMap<>(12345L);
        for (int i = 0; i < 4_000; i++) {
            map.put(i, "v");
        }
        assertHealthy(map, "distribution");
        LevelStats stats = map.levelStats();
        assertTrue(stats.averageHeight() > 1.6d && stats.averageHeight() < 2.5d, stats.toString());
        assertTrue(stats.count(1) > stats.count(2), stats.toString());
        assertTrue(stats.count(2) > stats.count(3), stats.toString());
        assertTrue(stats.height() >= 8, stats.toString());
        assertEquals(32, SkipListMap.MAX_LEVEL);
        assertEquals(0.5d, SkipListMap.LEVEL_PROBABILITY, 0.0d);
    }

    @ParameterizedTest
    @ValueSource(longs = {1L, 7L, 42L, 99L, 2024L, 1_000_003L})
    void matchesTreeMap(long seed) {
        assertMatches(null, seed, 2_000);
    }

    @ParameterizedTest
    @ValueSource(longs = {1L, 7L, 42L})
    void matchesTreeMapWithReverseOrder(long seed) {
        assertMatches(Comparator.reverseOrder(), seed, 1_000);
    }

    @Test
    void matchesTreeMapOnStrings() {
        long seed = 99L;
        RandomGenerator ops = new Random(seed);
        SkipListMap<String, String> skip = new SkipListMap<>(null, new Random(seed ^ 0x5DEECE66DL));
        TreeMap<String, String> tree = new TreeMap<>();
        for (int step = 0; step < 800; step++) {
            String at = "string step " + step;
            String key = Character.toString((char) ('a' + ops.nextInt(26))) + ops.nextInt(4);
            int roll = ops.nextInt(10);
            if (roll < 5) {
                String value = "v" + ops.nextInt(20);
                assertEquals(tree.put(key, value), skip.put(key, value), at);
            } else if (roll < 7) {
                assertEquals(tree.remove(key), skip.remove(key), at);
            }
            assertEquals(tree.size(), skip.size(), at);
            assertEquals(tree.get(key), skip.get(key), at);
            assertSameEntry(tree.floorEntry(key), skip.floorEntry(key), at);
            assertSameEntry(tree.ceilingEntry(key), skip.ceilingEntry(key), at);
            assertSameEntry(tree.lowerEntry(key), skip.lowerEntry(key), at);
            assertSameEntry(tree.higherEntry(key), skip.higherEntry(key), at);
            String other = Character.toString((char) ('a' + ops.nextInt(26))) + ops.nextInt(4);
            assertSubMap(skip, tree, key, ops.nextBoolean(), other, ops.nextBoolean(), at);
        }
        assertEquals(entriesOf(tree), entries(skip));
        assertHealthy(skip, "strings");
    }

    private static void assertMatches(Comparator<Integer> comparator, long seed, int steps) {
        RandomGenerator ops = new Random(seed);
        SkipListMap<Integer, String> skip = new SkipListMap<>(comparator, new Random(seed ^ 0x5DEECE66DL));
        TreeMap<Integer, String> tree = comparator == null ? new TreeMap<>() : new TreeMap<>(comparator);
        if (comparator == null) {
            assertNull(skip.comparator());
        } else {
            assertSame(comparator, skip.comparator());
        }
        for (int step = 0; step < steps; step++) {
            String at = "seed " + seed + " step " + step;
            int key = ops.nextInt(-40, 80);
            int roll = ops.nextInt(12);
            if (roll < 6) {
                String value = "v" + ops.nextInt(500);
                assertEquals(tree.put(key, value), skip.put(key, value), at);
            } else if (roll < 8) {
                assertEquals(tree.remove(key), skip.remove(key), at);
            } else if (roll == 9) {
                int other = ops.nextInt(-40, 80);
                assertSubMap(skip, tree, key, ops.nextBoolean(), other, ops.nextBoolean(), at);
            } else if (roll == 11) {
                tree.clear();
                skip.clear();
            }
            assertEquals(tree.size(), skip.size(), at);
            assertEquals(tree.isEmpty(), skip.isEmpty(), at);
            assertEquals(tree.containsKey(key), skip.containsKey(key), at);
            assertEquals(tree.get(key), skip.get(key), at);
            assertSameEntry(tree.firstEntry(), skip.firstEntry(), at);
            assertSameEntry(tree.lastEntry(), skip.lastEntry(), at);
            assertSameEntry(tree.floorEntry(key), skip.floorEntry(key), at);
            assertSameEntry(tree.ceilingEntry(key), skip.ceilingEntry(key), at);
            assertSameEntry(tree.lowerEntry(key), skip.lowerEntry(key), at);
            assertSameEntry(tree.higherEntry(key), skip.higherEntry(key), at);
            if (step % 100 == 0) {
                assertEquals(entriesOf(tree), entries(skip), at);
            }
            assertHealthy(skip, at);
        }
        assertEquals(entriesOf(tree), entries(skip), "seed " + seed);
    }

    private static void assertSubMap(
            SkipListMap<Integer, String> skip,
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
        NavigableMap<Integer, String> view;
        try {
            view = tree.subMap(from, fromInclusive, to, toInclusive);
        } catch (IllegalArgumentException ex) {
            throw new AssertionError(at + " skip accepted a range TreeMap rejected", ex);
        }
        List<SkipListMap.Entry<Integer, String>> expected = new ArrayList<>();
        for (Map.Entry<Integer, String> entry : view.entrySet()) {
            expected.add(new SkipListMap.Entry<>(entry.getKey(), entry.getValue()));
        }
        assertEquals(expected, actual, at);
    }

    private static void assertSubMap(
            SkipListMap<String, String> skip,
            NavigableMap<String, String> tree,
            String from,
            boolean fromInclusive,
            String to,
            boolean toInclusive,
            String at) {
        List<SkipListMap.Entry<String, String>> actual;
        try {
            actual = skip.subMap(from, fromInclusive, to, toInclusive);
        } catch (IllegalArgumentException ex) {
            assertThrows(
                    IllegalArgumentException.class,
                    () -> tree.subMap(from, fromInclusive, to, toInclusive),
                    at);
            return;
        }
        List<SkipListMap.Entry<String, String>> expected = new ArrayList<>();
        for (Map.Entry<String, String> entry : tree.subMap(from, fromInclusive, to, toInclusive).entrySet()) {
            expected.add(new SkipListMap.Entry<>(entry.getKey(), entry.getValue()));
        }
        assertEquals(expected, actual, at);
    }

    private static <K, V> void assertSameEntry(Map.Entry<K, V> expected, SkipListMap.Entry<K, V> actual, String at) {
        if (expected == null) {
            assertNull(actual, at);
            return;
        }
        assertNotNull(actual, at);
        assertEquals(expected.getKey(), actual.key(), at);
        assertEquals(expected.getValue(), actual.value(), at);
    }

    private static <K, V> List<SkipListMap.Entry<K, V>> entries(SkipListMap<K, V> map) {
        List<SkipListMap.Entry<K, V>> list = new ArrayList<>();
        for (SkipListMap.Entry<K, V> entry : map) {
            list.add(entry);
        }
        return list;
    }

    private static <K, V> List<SkipListMap.Entry<K, V>> entriesOf(TreeMap<K, V> tree) {
        List<SkipListMap.Entry<K, V>> list = new ArrayList<>();
        for (Map.Entry<K, V> entry : tree.entrySet()) {
            list.add(new SkipListMap.Entry<>(entry.getKey(), entry.getValue()));
        }
        return list;
    }

    private static List<SkipListMap.Entry<String, String>> range(
            TreeMap<String, String> tree, String from, boolean fromInclusive, String to, boolean toInclusive) {
        List<SkipListMap.Entry<String, String>> list = new ArrayList<>();
        for (Map.Entry<String, String> entry : tree.subMap(from, fromInclusive, to, toInclusive).entrySet()) {
            list.add(new SkipListMap.Entry<>(entry.getKey(), entry.getValue()));
        }
        return list;
    }

    private static SkipListMap.Entry<Integer, String> entry(int key, String value) {
        return new SkipListMap.Entry<>(key, value);
    }

    private static <K extends Comparable<? super K>, V> SkipListMap<K, V> natural(RandomGenerator random) {
        return new SkipListMap<>(null, random);
    }

    private static void assertHealthy(SkipListMap<?, ?> map, String at) {
        try {
            map.checkInvariants();
        } catch (IllegalStateException ex) {
            throw new AssertionError(at, ex);
        }
        LevelStats stats = map.levelStats();
        assertEquals(map.size(), stats.size(), at);
        assertEquals(map.height(), stats.height(), at);
        assertEquals(SkipListMap.MAX_LEVEL, stats.maxLevel(), at);
        int total = 0;
        long weighted = 0L;
        int previous = Integer.MAX_VALUE;
        for (int level = 1; level <= stats.maxLevel(); level++) {
            int reaching = stats.reaching(level);
            assertTrue(reaching <= previous, at);
            previous = reaching;
            total += stats.count(level);
            weighted += (long) level * stats.count(level);
        }
        assertEquals(stats.size(), total, at);
        assertEquals(stats.size(), stats.reaching(1), at);
        double expectedAverage = stats.size() == 0 ? 0.0d : (double) weighted / stats.size();
        assertEquals(Double.doubleToLongBits(expectedAverage), Double.doubleToLongBits(stats.averageHeight()), at);
        if (stats.size() == 0) {
            assertEquals(1, stats.height(), at);
        } else if (stats.height() < stats.maxLevel()) {
            assertEquals(0, stats.reaching(stats.height() + 1), at);
            assertTrue(stats.count(stats.height()) > 0, at);
        }
    }

    private static final class FixedRandom implements RandomGenerator {
        private final double value;

        private FixedRandom(double value) {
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

    private static final class ScriptedRandom implements RandomGenerator {
        private final double[] values;
        private int index;

        private ScriptedRandom(double... values) {
            if (values.length == 0) {
                throw new IllegalArgumentException("values");
            }
            this.values = values;
        }

        @Override
        public long nextLong() {
            return 0L;
        }

        @Override
        public double nextDouble() {
            double value = values[Math.min(index, values.length - 1)];
            index++;
            return value;
        }
    }
}
