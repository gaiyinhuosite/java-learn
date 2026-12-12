package io.github.gaiyinhuosite.bplustree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class BPlusTreeTest {

    @Test
    void rejectsTooSmallOrderAndNulls() {
        assertThrows(IllegalArgumentException.class, () -> new BPlusTree<Integer, String>(2));
        assertThrows(IllegalArgumentException.class, () -> new BPlusTree<Integer, String>(0));
        assertThrows(IllegalArgumentException.class, () -> new BPlusTree<Integer, String>(-4));

        BPlusTree<Integer, String> tree = new BPlusTree<>(4);
        assertThrows(NullPointerException.class, () -> tree.put(null, "a"));
        assertThrows(NullPointerException.class, () -> tree.put(1, null));
        assertThrows(NullPointerException.class, () -> tree.get(null));
        assertThrows(NullPointerException.class, () -> tree.delete(null));
        assertThrows(NullPointerException.class, () -> tree.rangeScan(null, 1));
        assertThrows(NullPointerException.class, () -> tree.rangeScan(1, null));
    }

    @Test
    void emptyTreeHasOneLeaf() {
        BPlusTree<Integer, String> tree = new BPlusTree<>(5);
        assertTrue(tree.isEmpty());
        assertEquals(0, tree.size());
        assertEquals(1, tree.height());
        assertEquals(1, tree.nodeCount());
        assertEquals(1, tree.leafCount());
        assertEquals(5, tree.maxKeys());
        assertEquals(2, tree.minKeys());
        assertEquals(1, new BPlusTree<Integer, String>(3).minKeys());
        assertEquals(2, new BPlusTree<Integer, String>(4).minKeys());
        assertEquals(8, new BPlusTree<Integer, String>(16).minKeys());
        assertNull(tree.get(1));
        assertNull(tree.delete(1));
        assertEquals(List.of(), tree.rangeScan(1, 3));
        assertEquals(List.of(), tree.rangeScan(3, 1));
        tree.validateInvariants();
        assertEquals(0, tree.stats().size());
    }

    @Test
    void overwriteKeepsTheShape() {
        BPlusTree<Integer, String> tree = new BPlusTree<>(4);
        assertNull(tree.put(1, "a"));
        assertEquals("a", tree.put(1, "b"));
        assertEquals("b", tree.get(1));
        assertEquals(1, tree.size());
        int nodes = tree.nodeCount();
        int height = tree.height();
        assertEquals("b", tree.put(1, "c"));
        assertEquals(nodes, tree.nodeCount());
        assertEquals(height, tree.height());
        assertEquals(1, tree.size());
        tree.validateInvariants();
    }

    @Test
    void splitGrowsHeightAndDeletingEverythingShrinksTheRoot() {
        for (int order : new int[] {3, 4, 5, 16}) {
            BPlusTree<Integer, String> tree = new BPlusTree<>(order);
            int height = tree.height();
            for (int key = 0; key < 200; key++) {
                assertNull(tree.put(key, "v" + key));
                assertTrue(tree.height() >= height, tree.stats().toString());
                height = tree.height();
                tree.validateInvariants();
            }
            assertTrue(tree.height() >= 2, tree.stats().toString());
            assertEquals(200, tree.size());
            List<BPlusTree.Entry<Integer, String>> all = new ArrayList<>();
            for (int key = 0; key < 200; key++) {
                all.add(new BPlusTree.Entry<>(key, "v" + key));
            }
            assertEquals(all, tree.rangeScan(0, 199));
            assertEquals(List.of(new BPlusTree.Entry<>(0, "v0")), tree.rangeScan(0, 0));
            assertEquals(List.of(new BPlusTree.Entry<>(199, "v199")), tree.rangeScan(199, 199));
            assertEquals(List.of(), tree.rangeScan(-10, -1));
            assertEquals(List.of(), tree.rangeScan(200, 250));
            assertEquals(slice(all, 20, 40), tree.rangeScan(20, 40));

            for (int key = 0; key < 200; key++) {
                assertEquals("v" + key, tree.delete(key));
                assertNull(tree.delete(key));
                assertTrue(tree.height() <= height, tree.stats().toString());
                height = tree.height();
                tree.validateInvariants();
                assertEquals(199 - key, tree.size());
            }
            assertEquals(0, tree.size());
            assertEquals(1, tree.height());
            assertEquals(1, tree.nodeCount());
            assertEquals(1, tree.leafCount());
            assertNull(tree.put(7, "again"));
            assertEquals("again", tree.get(7));
            tree.validateInvariants();
        }
    }

    @Test
    void scriptedEditsMatchTreeMap() {
        int[] keys = {5, 1, 9, 3, 7, 2, 8, 4, 6, 0, 10, 11, 12, -3, 15, 14, 13, 20, 18, 19, 17, 16};
        for (int order : new int[] {3, 4, 5, 16}) {
            BPlusTree<Integer, String> tree = new BPlusTree<>(order);
            TreeMap<Integer, String> map = new TreeMap<>();
            for (int key : keys) {
                applyPut(tree, map, key, "v" + key, "order " + order);
            }
            applyPut(tree, map, 5, "v5b", "overwrite");
            for (int key : new int[] {0, 1, 2, 3, 4, 5, 6, 100}) {
                applyDelete(tree, map, key, "order " + order);
            }
            List<Integer> rest = new ArrayList<>(map.keySet());
            rest.sort(Comparator.reverseOrder());
            for (Integer key : rest) {
                applyDelete(tree, map, key.intValue(), "order " + order);
            }
            assertTrue(tree.isEmpty());
            assertEquals(1, tree.height());
            tree.validateInvariants();
        }
    }

    @ParameterizedTest(name = "maxKeys={0} seed={1}")
    @CsvSource({
        "3, 1",
        "3, 7",
        "3, 99",
        "4, 1",
        "4, 42",
        "4, 2024",
        "5, 3",
        "5, 11",
        "5, 12345",
        "16, 1",
        "16, 8",
        "16, 4096"
    })
    void matchesTreeMap(int maxKeys, long seed) {
        exercise(maxKeys, seed, 2_500);
    }

    private static void exercise(int maxKeys, long seed, int steps) {
        Random random = new Random(seed);
        int domain = 320;
        BPlusTree<Integer, String> tree = new BPlusTree<>(maxKeys);
        TreeMap<Integer, String> map = new TreeMap<>();
        for (int step = 0; step < steps; step++) {
            int heightBefore = tree.height();
            int roll = random.nextInt(10);
            int key = random.nextInt(domain);
            String at = "maxKeys=" + maxKeys + " seed=" + seed + " step=" + step;
            if (roll < 6) {
                String value = "v" + random.nextInt(1_000);
                assertEquals(map.put(key, value), tree.put(key, value), at + " put " + key);
                assertTrue(tree.height() >= heightBefore, at);
            } else if (roll < 9) {
                assertEquals(map.remove(key), tree.delete(key), at + " delete " + key);
                assertTrue(tree.height() <= heightBefore, at);
            } else {
                int other = random.nextInt(domain);
                int from = Math.min(key, other);
                int to = Math.max(key, other);
                assertEquals(copy(map, from, to), tree.rangeScan(from, to), at + " scan");
                assertEquals(heightBefore, tree.height(), at);
            }
            assertEquals(map.size(), tree.size(), at);
            assertEquals(map.get(key), tree.get(key), at);
            tree.validateInvariants();
            if (map.isEmpty()) {
                assertEquals(List.of(), tree.rangeScan(0, domain));
            } else {
                assertEquals(
                        copy(map, map.firstKey(), map.lastKey()),
                        tree.rangeScan(map.firstKey(), map.lastKey()),
                        at);
            }
            int left = random.nextInt(domain);
            int right = random.nextInt(domain);
            int from = Math.min(left, right);
            int to = Math.max(left, right);
            assertEquals(copy(map, from, to), tree.rangeScan(from, to), at + " range");
        }
        List<Integer> remaining = new ArrayList<>(map.keySet());
        for (Integer key : remaining) {
            assertEquals(map.remove(key), tree.delete(key), "drain " + key);
            tree.validateInvariants();
        }
        assertTrue(tree.isEmpty());
        assertEquals(1, tree.height());
        assertEquals(1, tree.nodeCount());
        assertNull(tree.get(domain + 5));
        tree.validateInvariants();
    }

    private static void applyPut(
            BPlusTree<Integer, String> tree,
            TreeMap<Integer, String> map,
            int key,
            String value,
            String at) {
        int height = tree.height();
        assertEquals(map.put(key, value), tree.put(key, value), at);
        assertTrue(tree.height() >= height, at + " " + tree.stats());
        assertSame(tree, map, at);
    }

    private static void applyDelete(
            BPlusTree<Integer, String> tree, TreeMap<Integer, String> map, int key, String at) {
        int height = tree.height();
        assertEquals(map.remove(key), tree.delete(key), at);
        assertTrue(tree.height() <= height, at + " " + tree.stats());
        assertSame(tree, map, at);
    }

    private static void assertSame(BPlusTree<Integer, String> tree, TreeMap<Integer, String> map, String at) {
        assertEquals(map.size(), tree.size(), at);
        tree.validateInvariants();
        if (map.isEmpty()) {
            assertEquals(List.of(), tree.rangeScan(-100, 100), at);
            return;
        }
        assertEquals(copy(map, map.firstKey(), map.lastKey()), tree.rangeScan(map.firstKey(), map.lastKey()), at);
    }

    private static List<BPlusTree.Entry<Integer, String>> copy(TreeMap<Integer, String> map, int from, int to) {
        List<BPlusTree.Entry<Integer, String>> entries = new ArrayList<>();
        for (Map.Entry<Integer, String> entry : map.subMap(from, true, to, true).entrySet()) {
            entries.add(new BPlusTree.Entry<>(entry.getKey(), entry.getValue()));
        }
        return entries;
    }

    private static List<BPlusTree.Entry<Integer, String>> slice(
            List<BPlusTree.Entry<Integer, String>> entries, int from, int to) {
        List<BPlusTree.Entry<Integer, String>> slice = new ArrayList<>();
        for (BPlusTree.Entry<Integer, String> entry : entries) {
            if (entry.key() >= from && entry.key() <= to) {
                slice.add(entry);
            }
        }
        return slice;
    }
}
