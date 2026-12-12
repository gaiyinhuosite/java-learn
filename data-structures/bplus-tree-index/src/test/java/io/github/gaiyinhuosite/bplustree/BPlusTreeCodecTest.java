package io.github.gaiyinhuosite.bplustree;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.zip.CRC32;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BPlusTreeCodecTest {

    @Test
    void roundTripsLongStringIncludingEdges(@TempDir Path dir) {
        BPlusTree<Long, String> tree = new BPlusTree<>(4);
        tree.put(Long.valueOf(0), "");
        tree.put(Long.MIN_VALUE, "min");
        tree.put(Long.MAX_VALUE, "max");
        tree.put(Long.valueOf(-5), "负");
        tree.put(Long.valueOf(5), "五");
        tree.put(Long.valueOf(5), "五-2");
        tree.delete(Long.valueOf(0));
        tree.validateInvariants();

        Path file = dir.resolve("longs.bpt");
        BPlusTreeCodec.saveTo(tree, file, BPlusTreeCodec.LONG_STRING);
        BPlusTree<Long, String> loaded = BPlusTreeCodec.loadFrom(file, BPlusTreeCodec.LONG_STRING);
        assertSameLong(tree, loaded);
        loaded.put(Long.valueOf(9), "nine");
        loaded.delete(Long.MIN_VALUE);
        loaded.validateInvariants();
        assertEquals("nine", loaded.get(Long.valueOf(9)));
        assertNull(loaded.get(Long.MIN_VALUE));
        assertEquals("五-2", loaded.get(Long.valueOf(5)));

        BPlusTree<Long, String> empty = new BPlusTree<>(3);
        Path emptyFile = dir.resolve("empty.bpt");
        BPlusTreeCodec.saveTo(empty, emptyFile, BPlusTreeCodec.LONG_STRING);
        BPlusTree<Long, String> loadedEmpty = BPlusTreeCodec.loadFrom(emptyFile, BPlusTreeCodec.LONG_STRING);
        assertTrue(loadedEmpty.isEmpty());
        assertEquals(3, loadedEmpty.maxKeys());
        assertEquals(1, loadedEmpty.height());
        loadedEmpty.validateInvariants();
    }

    @Test
    void roundTripsStringBytes(@TempDir Path dir) {
        BPlusTree<String, byte[]> tree = new BPlusTree<>(5);
        tree.put("", new byte[0]);
        tree.put("a", new byte[] {1, 2, 3});
        tree.put("b", new byte[] {-1, 0, 127});
        tree.put("中", "索引".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        tree.put("a", new byte[] {9});
        tree.delete("b");
        tree.validateInvariants();

        Path file = dir.resolve("bytes.bpt");
        BPlusTreeCodec.saveTo(tree, file, BPlusTreeCodec.STRING_BYTES);
        BPlusTree<String, byte[]> loaded = BPlusTreeCodec.loadFrom(file, BPlusTreeCodec.STRING_BYTES);
        assertSameBytes(tree, loaded);
        assertArrayEquals(new byte[] {9}, loaded.get("a"));
        assertArrayEquals(new byte[0], loaded.get(""));
        assertNull(loaded.get("b"));

        BPlusTreeException mismatch = assertThrows(
                BPlusTreeException.class,
                () -> BPlusTreeCodec.loadFrom(file, BPlusTreeCodec.LONG_STRING));
        assertTrue(mismatch.getMessage().contains("format mismatch"), mismatch.getMessage());
    }

    @Test
    void randomSnapshotMatchesAndStaysEditable(@TempDir Path dir) {
        for (int order : new int[] {3, 4, 16}) {
            Random random = new Random(order * 17L);
            BPlusTree<Long, String> tree = new BPlusTree<>(order);
            TreeMap<Long, String> map = new TreeMap<>();
            for (int step = 0; step < 1_500; step++) {
                long key = random.nextInt(240) - 20L;
                if (random.nextInt(10) < 7) {
                    String value = "v" + random.nextInt(50);
                    assertEquals(map.put(key, value), tree.put(key, value));
                } else {
                    assertEquals(map.remove(key), tree.delete(key));
                }
                tree.validateInvariants();
            }
            Path file = dir.resolve("rand-" + order + ".bpt");
            BPlusTreeCodec.saveTo(tree, file, BPlusTreeCodec.LONG_STRING);
            BPlusTree<Long, String> loaded = BPlusTreeCodec.loadFrom(file, BPlusTreeCodec.LONG_STRING);
            assertSameLong(tree, loaded);
            assertEquals(tree.stats(), loaded.stats());
            for (int step = 0; step < 400; step++) {
                long key = random.nextInt(240) - 20L;
                if (random.nextBoolean()) {
                    String value = "n" + step;
                    assertEquals(map.put(key, value), loaded.put(key, value));
                } else {
                    assertEquals(map.remove(key), loaded.delete(key));
                }
                loaded.validateInvariants();
            }
            assertSameMap(loaded, map);
        }
    }

    @Test
    void randomStringBytesSnapshot(@TempDir Path dir) {
        Random random = new Random(99);
        BPlusTree<String, byte[]> tree = new BPlusTree<>(3);
        TreeMap<String, byte[]> map = new TreeMap<>();
        for (int step = 0; step < 800; step++) {
            String key = "k" + random.nextInt(180);
            if (random.nextInt(10) < 7) {
                byte[] value = new byte[random.nextInt(8)];
                random.nextBytes(value);
                map.put(key, value);
                tree.put(key, Arrays.copyOf(value, value.length));
            } else {
                map.remove(key);
                tree.delete(key);
            }
            tree.validateInvariants();
        }
        Path file = dir.resolve("strings.bpt");
        BPlusTreeCodec.saveTo(tree, file, BPlusTreeCodec.STRING_BYTES);
        BPlusTree<String, byte[]> loaded = BPlusTreeCodec.loadFrom(file, BPlusTreeCodec.STRING_BYTES);
        assertSameBytes(tree, loaded);
        assertSameBytesMap(loaded, map);
        loaded.put("after", new byte[] {1});
        loaded.validateInvariants();
        assertArrayEquals(new byte[] {1}, loaded.get("after"));
    }

    @Test
    void rejectsChecksumMagicVersionFormatAndTruncation(@TempDir Path dir) throws Exception {
        BPlusTree<Long, String> tree = new BPlusTree<>(4);
        for (long key = 0; key < 30; key++) {
            tree.put(key, "v" + key);
        }
        Path file = dir.resolve("index.bpt");
        BPlusTreeCodec.saveTo(tree, file, BPlusTreeCodec.LONG_STRING);
        byte[] original = Files.readAllBytes(file);

        byte[] flipped = Arrays.copyOf(original, original.length);
        flipped[30] ^= 0x01;
        Files.write(file, flipped);
        BPlusTreeException checksum = assertThrows(
                BPlusTreeException.class,
                () -> BPlusTreeCodec.loadFrom(file, BPlusTreeCodec.LONG_STRING));
        assertTrue(checksum.getMessage().contains("checksum mismatch"), checksum.getMessage());

        byte[] crcOnly = Arrays.copyOf(original, original.length);
        crcOnly[crcOnly.length - 1] ^= 0x01;
        Files.write(file, crcOnly);
        BPlusTreeException crc = assertThrows(
                BPlusTreeException.class,
                () -> BPlusTreeCodec.loadFrom(file, BPlusTreeCodec.LONG_STRING));
        assertTrue(crc.getMessage().contains("checksum mismatch"), crc.getMessage());

        byte[] magic = Arrays.copyOf(original, original.length);
        putInt(magic, 0, 0x00000000);
        rewriteChecksum(magic);
        Files.write(file, magic);
        BPlusTreeException badMagic = assertThrows(
                BPlusTreeException.class,
                () -> BPlusTreeCodec.loadFrom(file, BPlusTreeCodec.LONG_STRING));
        assertTrue(badMagic.getMessage().contains("bad magic"), badMagic.getMessage());

        byte[] version = Arrays.copyOf(original, original.length);
        putInt(version, 4, 99);
        rewriteChecksum(version);
        Files.write(file, version);
        BPlusTreeException badVersion = assertThrows(
                BPlusTreeException.class,
                () -> BPlusTreeCodec.loadFrom(file, BPlusTreeCodec.LONG_STRING));
        assertTrue(badVersion.getMessage().contains("unsupported version"), badVersion.getMessage());

        byte[] format = Arrays.copyOf(original, original.length);
        putInt(format, 8, 2);
        rewriteChecksum(format);
        Files.write(file, format);
        BPlusTreeException badFormat = assertThrows(
                BPlusTreeException.class,
                () -> BPlusTreeCodec.loadFrom(file, BPlusTreeCodec.LONG_STRING));
        assertTrue(badFormat.getMessage().contains("format mismatch"), badFormat.getMessage());

        Files.write(file, new byte[0]);
        BPlusTreeException empty = assertThrows(
                BPlusTreeException.class,
                () -> BPlusTreeCodec.loadFrom(file, BPlusTreeCodec.LONG_STRING));
        assertTrue(empty.getMessage().contains("truncated"), empty.getMessage());

        Files.write(file, new byte[] {1, 2, 3, 4, 5, 6, 7, 8, 9, 10});
        BPlusTreeException shortFile = assertThrows(
                BPlusTreeException.class,
                () -> BPlusTreeCodec.loadFrom(file, BPlusTreeCodec.LONG_STRING));
        assertTrue(shortFile.getMessage().contains("truncated"), shortFile.getMessage());

        Path missing = dir.resolve("missing.bpt");
        BPlusTreeException absent = assertThrows(
                BPlusTreeException.class,
                () -> BPlusTreeCodec.loadFrom(missing, BPlusTreeCodec.LONG_STRING));
        assertTrue(absent.getMessage().contains("cannot read"), absent.getMessage());

        Files.write(file, original);
        BPlusTree<Long, String> restored = BPlusTreeCodec.loadFrom(file, BPlusTreeCodec.LONG_STRING);
        assertSameLong(tree, restored);
    }

    @Test
    void demoMainWritesAReadableSnapshot(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("demo.bpt");
        Main.main(new String[] {file.toString()});
        byte[] bytes = Files.readAllBytes(file);
        assertTrue(bytes.length > 4);
        assertEquals(0x42, bytes[0]);
        assertEquals(0x50, bytes[1]);
        assertEquals(0x54, bytes[2]);
        assertEquals(0x31, bytes[3]);
        BPlusTree<Long, String> loaded = BPlusTreeCodec.loadFrom(file, BPlusTreeCodec.LONG_STRING);
        loaded.validateInvariants();
        assertEquals("v8-new", loaded.get(Long.valueOf(8)));
        assertNull(loaded.get(Long.valueOf(1)));
        assertNull(loaded.get(Long.valueOf(32)));
        assertEquals("v10", loaded.get(Long.valueOf(10)));
        List<BPlusTree.Entry<Long, String>> range = loaded.rangeScan(Long.valueOf(10), Long.valueOf(15));
        assertEquals(List.of(10L, 11L, 12L, 13L, 14L, 15L), keys(range));
    }

    @Test
    void saveRejectsNullArguments(@TempDir Path dir) {
        BPlusTree<Long, String> tree = new BPlusTree<>(4);
        Path file = dir.resolve("x.bpt");
        assertThrows(NullPointerException.class, () -> BPlusTreeCodec.saveTo(null, file, BPlusTreeCodec.LONG_STRING));
        assertThrows(NullPointerException.class, () -> BPlusTreeCodec.saveTo(tree, null, BPlusTreeCodec.LONG_STRING));
        assertThrows(
                NullPointerException.class,
                () -> BPlusTreeCodec.saveTo(tree, file, null));
        assertThrows(NullPointerException.class, () -> BPlusTreeCodec.loadFrom(null, BPlusTreeCodec.LONG_STRING));
        assertThrows(NullPointerException.class, () -> BPlusTreeCodec.loadFrom(file, null));
    }

    private static List<Long> keys(List<BPlusTree.Entry<Long, String>> entries) {
        List<Long> keys = new ArrayList<>();
        for (BPlusTree.Entry<Long, String> entry : entries) {
            keys.add(entry.key());
        }
        return keys;
    }

    private static void assertSameLong(BPlusTree<Long, String> left, BPlusTree<Long, String> right) {
        right.validateInvariants();
        assertEquals(left.stats(), right.stats());
        if (left.isEmpty()) {
            assertTrue(right.isEmpty());
            return;
        }
        Long low = Long.MIN_VALUE;
        Long high = Long.MAX_VALUE;
        assertEquals(left.rangeScan(low, high), right.rangeScan(low, high));
    }

    private static void assertSameMap(BPlusTree<Long, String> tree, TreeMap<Long, String> map) {
        tree.validateInvariants();
        assertEquals(map.size(), tree.size());
        if (map.isEmpty()) {
            assertEquals(List.of(), tree.rangeScan(Long.valueOf(0), Long.valueOf(1)));
            return;
        }
        List<BPlusTree.Entry<Long, String>> expected = new ArrayList<>();
        for (Map.Entry<Long, String> entry : map.entrySet()) {
            expected.add(new BPlusTree.Entry<>(entry.getKey(), entry.getValue()));
        }
        assertEquals(expected, tree.rangeScan(map.firstKey(), map.lastKey()));
    }

    private static void assertSameBytes(BPlusTree<String, byte[]> left, BPlusTree<String, byte[]> right) {
        right.validateInvariants();
        assertEquals(left.maxKeys(), right.maxKeys());
        assertEquals(left.size(), right.size());
        assertEquals(left.height(), right.height());
        List<BPlusTree.Entry<String, byte[]>> scan = right.rangeScan("", "\uffff");
        List<BPlusTree.Entry<String, byte[]>> original = left.rangeScan("", "\uffff");
        assertEquals(original.size(), scan.size());
        for (int i = 0; i < original.size(); i++) {
            assertEquals(original.get(i).key(), scan.get(i).key());
            assertArrayEquals(original.get(i).value(), scan.get(i).value());
        }
    }

    private static void assertSameBytesMap(BPlusTree<String, byte[]> tree, TreeMap<String, byte[]> map) {
        assertEquals(map.size(), tree.size());
        if (map.isEmpty()) {
            return;
        }
        List<BPlusTree.Entry<String, byte[]>> scan = tree.rangeScan(map.firstKey(), map.lastKey());
        assertEquals(map.size(), scan.size());
        int index = 0;
        for (Map.Entry<String, byte[]> entry : map.entrySet()) {
            assertEquals(entry.getKey(), scan.get(index).key());
            assertArrayEquals(entry.getValue(), scan.get(index).value());
            index++;
        }
    }

    private static void putInt(byte[] data, int offset, int value) {
        data[offset] = (byte) (value >>> 24);
        data[offset + 1] = (byte) (value >>> 16);
        data[offset + 2] = (byte) (value >>> 8);
        data[offset + 3] = (byte) value;
    }

    private static void rewriteChecksum(byte[] data) {
        CRC32 crc = new CRC32();
        crc.update(data, 0, data.length - 4);
        putInt(data, data.length - 4, (int) crc.getValue());
    }
}
