package io.github.gaiyinhuosite.lsm;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class LsmStoreTest {

    @Test
    void putGetOverwriteAndDelete(@TempDir Path dir) throws IOException {
        try (LsmStore store = LsmStore.open(dir)) {
            assertNull(store.get(b("missing")));
            assertTrue(store.scan(null, null).isEmpty());
            store.put(b("a"), b("1"));
            assertArrayEquals(b("1"), store.get(b("a")));
            store.put(b("a"), b("2"));
            assertArrayEquals(b("2"), store.get(b("a")));
            store.put(b("empty"), new byte[0]);
            assertArrayEquals(new byte[0], store.get(b("empty")));
            store.delete(b("a"));
            assertNull(store.get(b("a")));
            assertEquals(List.of(new Entry(b("empty"), new byte[0])), store.scan(null, null));
        }
        try (LsmStore store = LsmStore.open(dir)) {
            assertNull(store.get(b("a")));
            assertArrayEquals(new byte[0], store.get(b("empty")));
        }
    }

    @Test
    void tombstoneHidesAFlushedValue(@TempDir Path dir) {
        try (LsmStore store = LsmStore.open(dir)) {
            store.put(b("a"), b("old"));
            store.flush();
            store.delete(b("a"));
            assertNull(store.get(b("a")));
            assertTrue(store.scan(b("a"), b("b")).isEmpty());
            store.put(b("a"), b("new"));
            assertArrayEquals(b("new"), store.get(b("a")));
        }
    }

    @Test
    void newestSstableWinsAcrossFlushes(@TempDir Path dir) throws IOException {
        try (LsmStore store = LsmStore.open(dir)) {
            store.put(b("a"), b("v1"));
            store.put(b("b"), b("keep"));
            store.flush();
            store.put(b("a"), b("v2"));
            store.flush();
            store.delete(b("a"));
            store.flush();
            assertEquals(3, store.sstableCount());
            assertNull(store.get(b("a")));
            assertArrayEquals(b("keep"), store.get(b("b")));
            assertEquals(List.of(new Entry(b("b"), b("keep"))), store.scan(null, null));
        }
        try (LsmStore store = LsmStore.open(dir)) {
            assertNull(store.get(b("a")));
            assertArrayEquals(b("keep"), store.get(b("b")));
            assertEquals(0, Files.size(dir.resolve("WAL")));
            assertEquals(0, store.memTableBytes());
        }
    }

    @Test
    void flushesWhenTheMemtableCrossesTheThreshold(@TempDir Path dir) throws IOException {
        byte[] value = new byte[64];
        Arrays.fill(value, (byte) 7);
        try (LsmStore store = LsmStore.open(dir, new Options(64, 4096, 10))) {
            store.put(b("a"), value);
            store.put(b("b"), value);
            assertEquals(2, store.sstableCount());
            assertEquals(0, store.memTableBytes());
            assertEquals(0, Files.size(dir.resolve("WAL")));
            assertArrayEquals(value, store.get(b("a")));
            assertArrayEquals(value, store.get(b("b")));
        }
        try (LsmStore store = LsmStore.open(dir, new Options(64, 4096, 10))) {
            assertArrayEquals(value, store.get(b("a")));
            assertArrayEquals(value, store.get(b("b")));
        }
    }

    @Test
    void scanMergesMemtableAndSeveralTables(@TempDir Path dir) {
        try (LsmStore store = LsmStore.open(dir)) {
            store.put(b("a"), b("1"));
            store.put(b("c"), b("3"));
            store.put(b("e"), b("5"));
            store.flush();
            store.put(b("b"), b("2"));
            store.put(b("c"), b("9"));
            store.delete(b("e"));
            store.put(b("d"), b("4"));

            assertEquals(
                    List.of(
                            new Entry(b("a"), b("1")),
                            new Entry(b("b"), b("2")),
                            new Entry(b("c"), b("9")),
                            new Entry(b("d"), b("4"))),
                    store.scan(null, null));
            assertEquals(List.of(new Entry(b("b"), b("2")), new Entry(b("c"), b("9"))), store.scan(b("b"), b("d")));
            assertTrue(store.scan(b("d"), b("d")).isEmpty());
            assertTrue(store.scan(b("z"), b("a")).isEmpty());
            assertEquals(List.of(new Entry(b("d"), b("4"))), store.scan(b("d"), null));
        }
    }

    @Test
    void sparseIndexFindsKeysOnBlockBoundaries(@TempDir Path dir) throws IOException {
        Options options = new Options(1024 * 1024, 64, 10);
        byte[] value = new byte[80];
        Arrays.fill(value, (byte) 3);
        try (LsmStore store = LsmStore.open(dir, options)) {
            for (int i = 0; i < 10; i++) {
                store.put(b(String.format("%02d", i)), value);
            }
            store.flush();
            assertArrayEquals(value, store.get(b("00")));
            assertArrayEquals(value, store.get(b("09")));
            assertNull(store.get(b("02a")));
            List<Entry> range = store.scan(b("02"), b("08"));
            assertEquals(6, range.size());
            assertEquals("02", text(range.get(0).key()));
            assertEquals("07", text(range.get(5).key()));
        }
        Path table = onlySstable(dir);
        try (SSTableReader reader = SSTableReader.open(table)) {
            assertEquals(10, reader.blockCount());
            assertNull(reader.lookup(b("02a")));
            SSTableReader.Lookup found = reader.lookup(b("09"));
            assertTrue(found != null && found.sequence() > 0);
            assertArrayEquals(value, found.value());
        }
    }

    @Test
    void bloomFilterSkipsAbsentKeysAndNeverDropsAPresentOne(@TempDir Path dir) throws IOException {
        Options options = new Options(1024 * 1024, 4096, 10);
        try (LsmStore store = LsmStore.open(dir, options)) {
            for (int i = 0; i < 80; i++) {
                store.put(numberKey(i), b("v" + i));
            }
            store.flush();
            for (int i = 0; i < 80; i++) {
                assertArrayEquals(b("v" + i), store.get(numberKey(i)));
            }
            long rejected = store.bloomRejections();
            for (int i = 10_000; i < 10_200; i++) {
                assertNull(store.get(numberKey(i)));
            }
            assertTrue(store.bloomRejections() >= rejected + 160, "rejections " + store.bloomRejections());
        }
        try (SSTableReader reader = SSTableReader.open(onlySstable(dir))) {
            for (int i = 0; i < 80; i++) {
                assertTrue(reader.mightContain(numberKey(i)));
            }
            int misses = 0;
            for (int i = 10_000; i < 11_000; i++) {
                if (!reader.mightContain(numberKey(i))) {
                    misses++;
                }
            }
            assertTrue(misses > 900, "bloom misses " + misses);
        }
    }

    @Test
    void compactionDropsOldVersionsAndReclaimsSpace(@TempDir Path dir) throws IOException {
        byte[] big = new byte[8192];
        Arrays.fill(big, (byte) 'x');
        try (LsmStore store = LsmStore.open(dir)) {
            store.put(b("big"), big);
            store.flush();
            store.put(b("big"), b("small"));
            store.flush();
            store.delete(b("big"));
            store.flush();
            store.put(b("keep"), b("yes"));
            store.flush();
            List<Path> before = sstables(dir);
            long beforeBytes = bytes(before);
            assertEquals(4, before.size());
            assertTrue(beforeBytes > 8192);

            store.compact();
            assertEquals(1, store.sstableCount());
            assertNull(store.get(b("big")));
            assertArrayEquals(b("yes"), store.get(b("keep")));
            List<Path> after = sstables(dir);
            assertEquals(1, after.size());
            assertFalse(before.contains(after.get(0)));
            assertTrue(bytes(after) < beforeBytes / 2, "after " + bytes(after) + " before " + beforeBytes);
            assertEquals(List.of(new Entry(b("keep"), b("yes"))), store.scan(null, null));
            assertNoTemporaryFiles(dir);
        }
        try (LsmStore store = LsmStore.open(dir)) {
            assertNull(store.get(b("big")));
            assertArrayEquals(b("yes"), store.get(b("keep")));
            assertEquals(1, store.sstableCount());
        }
    }

    @Test
    void compactionRemovesATableThatIsOnlyTombstones(@TempDir Path dir) throws IOException {
        try (LsmStore store = LsmStore.open(dir)) {
            store.put(b("a"), b("1"));
            store.delete(b("a"));
            store.flush();
            store.compact();
            assertEquals(0, store.sstableCount());
            assertNull(store.get(b("a")));
            assertTrue(sstables(dir).isEmpty());
            store.put(b("b"), b("2"));
            assertArrayEquals(b("2"), store.get(b("b")));
        }
        try (LsmStore store = LsmStore.open(dir)) {
            assertNull(store.get(b("a")));
            assertArrayEquals(b("2"), store.get(b("b")));
        }
    }

    @Test
    void memtableTombstoneStillHidesACompactedValue(@TempDir Path dir) throws IOException {
        try (LsmStore store = LsmStore.open(dir)) {
            store.put(b("a"), b("v1"));
            store.flush();
            store.delete(b("a"));
            store.compact();
            assertNull(store.get(b("a")));
            try (SSTableReader reader = SSTableReader.open(onlySstable(dir))) {
                SSTableReader.Lookup lookup = reader.lookup(b("a"));
                assertTrue(lookup != null);
                assertArrayEquals(b("v1"), lookup.value());
            }
        }
        try (LsmStore store = LsmStore.open(dir)) {
            assertNull(store.get(b("a")));
        }
    }

    @Test
    void unflushedWritesSurviveCompactionAndReopen(@TempDir Path dir) {
        try (LsmStore store = LsmStore.open(dir)) {
            store.put(b("a"), b("1"));
            store.flush();
            store.put(b("b"), b("2"));
            store.compact();
            assertEquals(1, store.sstableCount());
            assertTrue(store.memTableBytes() > 0);
        }
        try (LsmStore store = LsmStore.open(dir)) {
            assertArrayEquals(b("1"), store.get(b("a")));
            assertArrayEquals(b("2"), store.get(b("b")));
        }
    }

    @Test
    void replaysUnflushedPutsAndDeletes(@TempDir Path dir) {
        try (LsmStore store = LsmStore.open(dir)) {
            store.put(b("a"), b("1"));
            store.put(b("b"), b("2"));
            store.put(b("a"), b("3"));
            store.delete(b("b"));
            store.put(b("c"), b("4"));
        }
        try (LsmStore store = LsmStore.open(dir)) {
            assertArrayEquals(b("3"), store.get(b("a")));
            assertNull(store.get(b("b")));
            assertArrayEquals(b("4"), store.get(b("c")));
            store.put(b("d"), b("5"));
            assertArrayEquals(b("5"), store.get(b("d")));
        }
    }

    @Test
    void truncatesATornTailAndKeepsEarlierRecords(@TempDir Path dir) throws IOException {
        try (LsmStore store = LsmStore.open(dir)) {
            store.put(b("a"), b("1"));
            store.put(b("b"), b("2"));
        }
        long keep = Files.size(dir.resolve("WAL"));
        try (LsmStore store = LsmStore.open(dir)) {
            store.put(b("c"), b("3"));
        }
        byte[] wal = Files.readAllBytes(dir.resolve("WAL"));
        assertTrue(wal.length > keep + 3);
        Files.write(dir.resolve("WAL"), Arrays.copyOf(wal, (int) keep + 3));

        try (LsmStore store = LsmStore.open(dir)) {
            assertArrayEquals(b("1"), store.get(b("a")));
            assertArrayEquals(b("2"), store.get(b("b")));
            assertNull(store.get(b("c")));
            assertEquals(keep, Files.size(dir.resolve("WAL")));
            store.put(b("d"), b("4"));
        }
        try (LsmStore store = LsmStore.open(dir)) {
            assertArrayEquals(b("4"), store.get(b("d")));
            assertNull(store.get(b("c")));
        }
    }

    @Test
    void checksumMismatchOnTheLastRecordTruncatesIt(@TempDir Path dir) throws IOException {
        try (LsmStore store = LsmStore.open(dir)) {
            store.put(b("a"), b("1"));
            store.put(b("b"), b("2"));
        }
        long keep = Files.size(dir.resolve("WAL"));
        try (LsmStore store = LsmStore.open(dir)) {
            store.put(b("c"), b("3"));
        }
        byte[] wal = Files.readAllBytes(dir.resolve("WAL"));
        wal[wal.length - 1] ^= 0x5a;
        Files.write(dir.resolve("WAL"), wal);

        try (LsmStore store = LsmStore.open(dir)) {
            assertArrayEquals(b("1"), store.get(b("a")));
            assertArrayEquals(b("2"), store.get(b("b")));
            assertNull(store.get(b("c")));
            assertEquals(keep, Files.size(dir.resolve("WAL")));
        }
    }

    @Test
    void discardsGarbageAppendedAfterValidRecords(@TempDir Path dir) throws IOException {
        try (LsmStore store = LsmStore.open(dir)) {
            store.put(b("a"), b("1"));
            store.flush();
            assertEquals(0, Files.size(dir.resolve("WAL")));
            store.put(b("b"), b("2"));
        }
        long keep = Files.size(dir.resolve("WAL"));
        Files.write(dir.resolve("WAL"), new byte[] {1, 2, 3, 4, 5, 6, 7}, StandardOpenOption.APPEND);
        try (LsmStore store = LsmStore.open(dir)) {
            assertArrayEquals(b("1"), store.get(b("a")));
            assertArrayEquals(b("2"), store.get(b("b")));
            assertEquals(keep, Files.size(dir.resolve("WAL")));
        }
    }

    @Test
    void flushedDataSurvivesADamagedWal(@TempDir Path dir) throws IOException {
        try (LsmStore store = LsmStore.open(dir)) {
            store.put(b("a"), b("1"));
            store.flush();
            store.put(b("b"), b("2"));
        }
        try (var file = new java.io.RandomAccessFile(dir.resolve("WAL").toFile(), "rw")) {
            file.setLength(5);
        }
        try (LsmStore store = LsmStore.open(dir)) {
            assertArrayEquals(b("1"), store.get(b("a")));
            assertNull(store.get(b("b")));
            assertEquals(0, Files.size(dir.resolve("WAL")));
        }
    }

    @Test
    void dropsOrphanTablesAndTemporaryFiles(@TempDir Path dir) throws IOException {
        try (LsmStore store = LsmStore.open(dir)) {
            store.put(b("a"), b("1"));
            store.flush();
        }
        Files.write(dir.resolve("sst-000099.sst"), new byte[] {9, 9, 9});
        Files.write(dir.resolve("MANIFEST.tmp"), new byte[] {1});
        try (LsmStore store = LsmStore.open(dir)) {
            assertArrayEquals(b("1"), store.get(b("a")));
            assertEquals(1, store.sstableCount());
        }
        assertFalse(Files.exists(dir.resolve("sst-000099.sst")));
        assertFalse(Files.exists(dir.resolve("MANIFEST.tmp")));
        assertTrue(Files.readString(dir.resolve("MANIFEST")).startsWith("LSMMAN1\n"));
    }

    @Test
    void damagedDataBlockFailsTheRead(@TempDir Path dir) throws IOException {
        try (LsmStore store = LsmStore.open(dir)) {
            store.put(b("a"), b("value"));
            store.flush();
        }
        Path table = onlySstable(dir);
        byte[] raw = Files.readAllBytes(table);
        raw[8] ^= 0x22;
        Files.write(table, raw);
        try (LsmStore store = LsmStore.open(dir)) {
            assertThrows(LsmException.class, () -> store.get(b("a")));
        }
    }

    @Test
    void rejectsASecondOpenAndAClosedStore(@TempDir Path dir) {
        LsmStore store = LsmStore.open(dir);
        try {
            assertThrows(LsmException.class, () -> LsmStore.open(dir));
            store.put(b("a"), b("1"));
        } finally {
            store.close();
        }
        store.close();
        assertThrows(IllegalStateException.class, () -> store.get(b("a")));
        assertThrows(IllegalStateException.class, store::flush);
        try (LsmStore reopened = LsmStore.open(dir)) {
            assertArrayEquals(b("1"), reopened.get(b("a")));
        }
    }

    @Test
    void rejectsNullArgumentsAndOversizedKeys(@TempDir Path dir) {
        try (LsmStore store = LsmStore.open(dir)) {
            assertThrows(NullPointerException.class, () -> store.put(null, b("a")));
            assertThrows(NullPointerException.class, () -> store.put(b("a"), null));
            assertThrows(NullPointerException.class, () -> store.delete(null));
            assertThrows(NullPointerException.class, () -> store.get(null));
            assertThrows(IllegalArgumentException.class, () -> store.put(new byte[1 << 20 + 1], b("a")));
            store.flush();
            store.compact();
            assertEquals(0, store.sstableCount());
        }
        assertThrows(IllegalArgumentException.class, () -> new Options(16, 4096, 10));
        assertThrows(IllegalArgumentException.class, () -> new Options(1024, 16, 10));
        assertThrows(IllegalArgumentException.class, () -> new Options(1024, 4096, 0));
    }

    @ParameterizedTest
    @ValueSource(longs = {1L, 7L, 42L, 99L})
    void matchesTreeMap(long seed, @TempDir Path dir) {
        Random random = new Random(seed);
        TreeMap<ByteKey, byte[]> oracle = new TreeMap<>();
        Options options = new Options(180, 96, 8);
        try (LsmStore store = LsmStore.open(dir, options)) {
            for (int step = 0; step < 250; step++) {
                int keyNumber = random.nextInt(20);
                byte[] key = numberKey(keyNumber);
                int roll = random.nextInt(10);
                if (roll < 6) {
                    byte[] value = new byte[random.nextInt(1, 12)];
                    random.nextBytes(value);
                    oracle.put(new ByteKey(Arrays.copyOf(key, key.length)), Arrays.copyOf(value, value.length));
                    store.put(key, value);
                } else if (roll < 8) {
                    oracle.remove(new ByteKey(key));
                    store.delete(key);
                } else if (roll == 8) {
                    assertArrayEquals(oracle.get(new ByteKey(key)), store.get(key), "get @" + seed + " step " + step);
                } else {
                    int left = random.nextInt(20);
                    int right = random.nextInt(20);
                    if (left > right) {
                        int swap = left;
                        left = right;
                        right = swap;
                    }
                    assertRange(oracle, store, numberKey(left), numberKey(right), seed, step);
                }
                if (step % 25 == 24) {
                    if (random.nextBoolean()) {
                        store.flush();
                    } else {
                        store.compact();
                    }
                    assertVisible(oracle, store, seed, step);
                }
            }
            assertVisible(oracle, store, seed, 250);
        }
        try (LsmStore store = LsmStore.open(dir, options)) {
            assertVisible(oracle, store, seed, -1);
        }
    }

    private static void assertVisible(TreeMap<ByteKey, byte[]> oracle, LsmStore store, long seed, int step) {
        List<Entry> expected = new ArrayList<>();
        for (var entry : oracle.entrySet()) {
            expected.add(new Entry(entry.getKey().bytes, entry.getValue()));
            assertArrayEquals(entry.getValue(), store.get(entry.getKey().bytes), "get @" + seed + " step " + step);
        }
        assertEquals(expected, store.scan(null, null), "scan @" + seed + " step " + step);
        assertNull(store.get(b("missing-" + seed)));
    }

    private static void assertRange(
            TreeMap<ByteKey, byte[]> oracle,
            LsmStore store,
            byte[] from,
            byte[] to,
            long seed,
            int step) {
        List<Entry> expected = new ArrayList<>();
        for (var entry : oracle.subMap(new ByteKey(from), new ByteKey(to)).entrySet()) {
            expected.add(new Entry(entry.getKey().bytes, entry.getValue()));
        }
        assertEquals(expected, store.scan(from, to), "range @" + seed + " step " + step);
    }

    private static byte[] b(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private static String text(byte[] data) {
        return new String(data, StandardCharsets.UTF_8);
    }

    private static byte[] numberKey(int value) {
        return b(String.format("%04d", value));
    }

    private static List<Path> sstables(Path dir) throws IOException {
        try (Stream<Path> listing = Files.list(dir)) {
            return listing
                    .filter(path -> {
                        String name = path.getFileName().toString();
                        return name.startsWith("sst-") && name.endsWith(".sst");
                    })
                    .sorted()
                    .toList();
        }
    }

    private static Path onlySstable(Path dir) throws IOException {
        List<Path> tables = sstables(dir);
        assertEquals(1, tables.size());
        return tables.get(0);
    }

    private static long bytes(List<Path> paths) throws IOException {
        long total = 0;
        for (Path path : paths) {
            total += Files.size(path);
        }
        return total;
    }

    private static void assertNoTemporaryFiles(Path dir) throws IOException {
        try (Stream<Path> listing = Files.list(dir)) {
            assertTrue(listing.noneMatch(path -> path.getFileName().toString().endsWith(".tmp")));
        }
    }

    private static final class ByteKey implements Comparable<ByteKey> {
        private final byte[] bytes;

        private ByteKey(byte[] bytes) {
            this.bytes = bytes;
        }

        @Override
        public int compareTo(ByteKey other) {
            return Bytes.compare(bytes, other.bytes);
        }

        @Override
        public boolean equals(Object obj) {
            return obj instanceof ByteKey other && Arrays.equals(bytes, other.bytes);
        }

        @Override
        public int hashCode() {
            return Arrays.hashCode(bytes);
        }
    }
}
