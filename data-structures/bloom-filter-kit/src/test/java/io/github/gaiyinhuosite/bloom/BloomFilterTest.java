package io.github.gaiyinhuosite.bloom;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.zip.CRC32;
import org.junit.jupiter.api.Test;

class BloomFilterTest {

    @Test
    void sizesTheBitArrayAndHashCountFromTheTargetRate() {
        BloomFilter filter = BloomFilter.create(100_000L, 0.01d);
        assertEquals(958_506, filter.bitSize());
        assertEquals(7, filter.hashCount());
        assertTrue(filter.payloadBytes() >= (filter.bitSize() + 7) / 8);
    }

    @Test
    void insertedKeysAreNeverFalseNegatives() {
        long inserted = 20_000L;
        BloomFilter filter = BloomFilter.create(inserted, 0.01d);
        assertTrue(filter.add(Keys.ofLong(0L)));
        assertFalse(filter.add(Keys.ofLong(0L)));
        for (long key = 1; key < inserted; key++) {
            filter.add(Keys.ofLong(key));
            assertFalse(filter.add(Keys.ofLong(key)));
        }
        for (long key = 0; key < inserted; key++) {
            assertTrue(filter.mightContain(Keys.ofLong(key)), "false negative at " + key);
        }

        BloomFilter emptyKey = BloomFilter.create(100L, 0.01d);
        assertFalse(emptyKey.mightContain(new byte[0]));
        assertTrue(emptyKey.add(new byte[0]));
        assertTrue(emptyKey.mightContain(new byte[0]));
    }

    @Test
    void empiricalFalsePositiveRateStaysInsideTheSamplingBound() {
        long inserted = 20_000L;
        double target = 0.01d;
        BloomFilter filter = BloomFilter.create(inserted, target);
        for (long key = 0; key < inserted; key++) {
            filter.add(Keys.ofLong(key));
        }
        int probes = 50_000;
        int falsePositives = 0;
        for (int probe = 0; probe < probes; probe++) {
            if (filter.mightContain(Keys.ofLong(inserted + probe))) {
                falsePositives++;
            }
        }
        double empirical = falsePositives / (double) probes;
        double theoretical = filter.expectedFalsePositiveRate(inserted);
        double deviation = Math.sqrt(theoretical * (1.0d - theoretical) / probes);
        double bound = theoretical + 6.0d * deviation;
        assertTrue(theoretical < target * 1.05d, "theoretical " + theoretical);
        assertTrue(empirical <= bound, "empirical " + empirical + " bound " + bound);
        assertTrue(empirical < target * 2.0d, "empirical " + empirical);
        assertTrue(falsePositives > 0, "expected some false positives");
    }

    @Test
    void approximateCountTracksTheInsertedKeys() {
        long inserted = 20_000L;
        BloomFilter filter = BloomFilter.create(inserted, 0.01d);
        assertEquals(0L, filter.approximateElementCount());
        for (long key = 0; key < inserted; key++) {
            filter.add(Keys.ofLong(key));
        }
        long estimate = filter.approximateElementCount();
        double error = Math.abs(estimate - inserted) / (double) inserted;
        assertTrue(error < 0.05d, "estimate " + estimate);
    }

    @Test
    void saturatedBitArrayReportsAnUnboundedCount() {
        BloomFilter filter = BloomFilter.create(1L, 0.99d);
        assertEquals(1, filter.bitSize());
        filter.add(Keys.ofLong(1L));
        assertEquals(1L, filter.setBitCount());
        assertEquals(Long.MAX_VALUE, filter.approximateElementCount());
        assertTrue(filter.mightContain(Keys.ofLong(2L)));
    }

    @Test
    void unionIsABitwiseOrAndLeavesBothInputsAlone() {
        BloomFilter left = BloomFilter.create(2_000L, 0.01d);
        BloomFilter right = BloomFilter.create(2_000L, 0.01d);
        for (long key = 0; key < 1_000L; key++) {
            left.add(Keys.ofLong(key));
        }
        for (long key = 500L; key < 1_500L; key++) {
            right.add(Keys.ofLong(key));
        }
        long leftBits = left.setBitCount();
        long rightBits = right.setBitCount();
        BloomFilter merged = left.union(right);
        BloomFilter swapped = right.union(left);

        assertEquals(leftBits, left.setBitCount());
        assertEquals(rightBits, right.setBitCount());
        assertEquals(merged, swapped);
        assertTrue(merged.setBitCount() >= leftBits);
        assertTrue(merged.setBitCount() >= rightBits);
        for (long key = 0; key < 1_500L; key++) {
            assertTrue(merged.mightContain(Keys.ofLong(key)), "missing " + key);
        }
        assertFalse(left.mightContain(Keys.ofLong(1_400L)));
        assertFalse(right.mightContain(Keys.ofLong(10L)));

        long[] or = words(left.toBytes());
        long[] other = words(right.toBytes());
        for (int i = 0; i < or.length; i++) {
            or[i] |= other[i];
        }
        assertArrayEquals(or, words(merged.toBytes()));
    }

    @Test
    void binaryRoundTripPreservesBitsAndRejectsDamage() {
        BloomFilter filter = BloomFilter.create(1_000L, 0.02d);
        filter.add(Keys.ofLong(1L));
        filter.add(Keys.ofLong(2L));
        filter.add(new byte[0]);
        byte[] encoded = filter.toBytes();
        BloomFilter restored = BloomFilter.fromBytes(encoded);
        assertEquals(filter, restored);
        assertEquals(filter.hashCode(), restored.hashCode());
        assertTrue(restored.mightContain(Keys.ofLong(1L)));
        assertTrue(restored.mightContain(Keys.ofLong(2L)));
        assertTrue(restored.mightContain(new byte[0]));
        assertFalse(restored.mightContain(Keys.ofLong(3L)));

        byte[] flipped = encoded.clone();
        flipped[20] ^= 0x01;
        assertThrows(IllegalArgumentException.class, () -> BloomFilter.fromBytes(flipped));

        byte[] badMagic = encoded.clone();
        badMagic[0] ^= 0x01;
        assertThrows(IllegalArgumentException.class, () -> BloomFilter.fromBytes(badMagic));

        byte[] badVersion = encoded.clone();
        ByteBuffer.wrap(badVersion).order(ByteOrder.BIG_ENDIAN).putInt(4, 2);
        rewriteCrc(badVersion);
        assertThrows(IllegalArgumentException.class, () -> BloomFilter.fromBytes(badVersion));

        assertThrows(IllegalArgumentException.class, () -> BloomFilter.fromBytes(new byte[8]));
        assertThrows(NullPointerException.class, () -> BloomFilter.fromBytes(null));
    }

    @Test
    void rejectsBadArgumentsAndMismatchedUnions() {
        assertThrows(IllegalArgumentException.class, () -> BloomFilter.create(0L, 0.01d));
        assertThrows(IllegalArgumentException.class, () -> BloomFilter.create(-1L, 0.01d));
        assertThrows(IllegalArgumentException.class, () -> BloomFilter.create(10L, 0.0d));
        assertThrows(IllegalArgumentException.class, () -> BloomFilter.create(10L, 1.0d));
        assertThrows(IllegalArgumentException.class, () -> BloomFilter.create(10L, Double.NaN));
        BloomFilter filter = BloomFilter.create(100L, 0.01d);
        assertThrows(NullPointerException.class, () -> filter.add(null));
        assertThrows(NullPointerException.class, () -> filter.mightContain(null));
        assertThrows(NullPointerException.class, () -> filter.union(null));
        assertThrows(IllegalArgumentException.class, () -> filter.expectedFalsePositiveRate(-1L));
        BloomFilter other = BloomFilter.create(100L, 0.001d);
        assertNotEquals(filter.bitSize(), other.bitSize());
        assertThrows(IllegalArgumentException.class, () -> filter.union(other));
        assertEquals(0.0d, filter.expectedFalsePositiveRate(0L));
    }

    private static long[] words(byte[] encoded) {
        ByteBuffer buffer = ByteBuffer.wrap(encoded).order(ByteOrder.BIG_ENDIAN);
        assertEquals(BloomFilter.MAGIC, buffer.getInt());
        assertEquals(BloomFilter.VERSION, buffer.getInt());
        buffer.getInt();
        int bits = buffer.getInt();
        int wordCount = (bits >>> 6) + ((bits & 63) == 0 ? 0 : 1);
        long[] values = new long[wordCount];
        for (int i = 0; i < wordCount; i++) {
            values[i] = buffer.getLong();
        }
        return values;
    }

    private static void rewriteCrc(byte[] encoded) {
        int body = encoded.length - Integer.BYTES;
        CRC32 crc = new CRC32();
        crc.update(encoded, 0, body);
        ByteBuffer.wrap(encoded).order(ByteOrder.BIG_ENDIAN).putInt(body, (int) crc.getValue());
    }
}
