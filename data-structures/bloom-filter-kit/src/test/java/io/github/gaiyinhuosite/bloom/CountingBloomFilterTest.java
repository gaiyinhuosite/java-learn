package io.github.gaiyinhuosite.bloom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class CountingBloomFilterTest {

    @Test
    void addAndRemoveKeepSiblingKeys() {
        long inserted = 8_000L;
        CountingBloomFilter filter = CountingBloomFilter.create(inserted, 0.01d);
        assertEquals(4, filter.bitsPerCounter());
        assertEquals(15, filter.maximumCount());
        for (long key = 0; key < inserted; key++) {
            filter.add(Keys.ofLong(key));
        }
        for (long key = 0; key < inserted; key += 2L) {
            filter.remove(Keys.ofLong(key));
        }
        int keptMisses = 0;
        int removedStillSeen = 0;
        int removed = 0;
        for (long key = 0; key < inserted; key++) {
            boolean present = filter.mightContain(Keys.ofLong(key));
            if ((key & 1L) == 0L) {
                removed++;
                if (present) {
                    removedStillSeen++;
                }
            } else if (!present) {
                keptMisses++;
            }
        }
        assertEquals(0, keptMisses);
        double residual = removedStillSeen / (double) removed;
        assertTrue(residual < 0.05d, "removed keys still visible " + residual);
        for (int index = 0; index < filter.counterCount(); index++) {
            int value = filter.counterAt(index);
            assertTrue(value >= 0 && value <= filter.maximumCount(), "counter " + value);
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 3, 4, 7, 8})
    void countersSaturateWithoutWrapping(int bits) {
        CountingBloomFilter filter = CountingBloomFilter.raw(64, 3, bits);
        byte[] key = Keys.ofLong(42L);
        int extra = 5;
        for (int time = 0; time < filter.maximumCount() + extra; time++) {
            filter.add(key);
        }
        assertTrue(filter.mightContain(key));
        for (int index : filter.hashIndexes(key)) {
            assertEquals(filter.maximumCount(), filter.counterAt(index));
        }
        for (int time = 0; time < filter.maximumCount(); time++) {
            filter.remove(key);
        }
        assertFalse(filter.mightContain(key));
        for (int index : filter.hashIndexes(key)) {
            assertEquals(0, filter.counterAt(index));
        }
        for (int time = 0; time < extra; time++) {
            filter.remove(key);
        }
        assertFalse(filter.mightContain(key));
        for (int index : filter.hashIndexes(key)) {
            assertEquals(0, filter.counterAt(index), "underflow wrapped");
        }
    }

    @Test
    void oneAddMatchesOneRemoveWhenTheKeyIsAlone() {
        CountingBloomFilter filter = CountingBloomFilter.create(1_000L, 0.01d);
        byte[] key = Keys.ofLong(7L);
        assertFalse(filter.mightContain(key));
        filter.add(key);
        filter.add(key);
        filter.remove(key);
        assertTrue(filter.mightContain(key));
        filter.remove(key);
        assertFalse(filter.mightContain(key));
        filter.remove(key);
        assertFalse(filter.mightContain(key));
    }

    @Test
    void packedCountersDoNotClobberTheirNeighbors() {
        for (int bits = 1; bits <= 8; bits++) {
            CountingBloomFilter filter = CountingBloomFilter.raw(47, 1, bits);
            for (int index = 0; index < filter.counterCount(); index++) {
                filter.setCounterAt(index, index % (filter.maximumCount() + 1));
            }
            byte[] key = Keys.ofLong(9L + bits);
            int target = filter.hashIndexes(key)[0];
            int before = filter.counterAt(target);
            filter.add(key);
            int expected = Math.min(filter.maximumCount(), before + 1);
            assertEquals(expected, filter.counterAt(target), "bits " + bits);
            for (int index = 0; index < filter.counterCount(); index++) {
                if (index == target) {
                    continue;
                }
                assertEquals(index % (filter.maximumCount() + 1), filter.counterAt(index), "bits " + bits);
            }
            assertEquals(0, spareHighBits(filter), "bits " + bits);
        }
    }

    @Test
    void rejectsBadDimensions() {
        assertThrows(IllegalArgumentException.class, () -> CountingBloomFilter.create(0L, 0.01d));
        assertThrows(IllegalArgumentException.class, () -> CountingBloomFilter.create(10L, 0.0d));
        assertThrows(IllegalArgumentException.class, () -> CountingBloomFilter.create(10L, 0.01d, 0));
        assertThrows(IllegalArgumentException.class, () -> CountingBloomFilter.create(10L, 0.01d, 9));
        assertThrows(IllegalArgumentException.class, () -> CountingBloomFilter.raw(0, 1, 4));
        assertThrows(IllegalArgumentException.class, () -> CountingBloomFilter.raw(4, 0, 4));
        CountingBloomFilter filter = CountingBloomFilter.raw(4, 1, 4);
        assertThrows(NullPointerException.class, () -> filter.add(null));
        assertThrows(NullPointerException.class, () -> filter.remove(null));
        assertThrows(NullPointerException.class, () -> filter.mightContain(null));
        assertThrows(IndexOutOfBoundsException.class, () -> filter.counterAt(-1));
        assertThrows(IndexOutOfBoundsException.class, () -> filter.counterAt(4));
        assertThrows(IllegalArgumentException.class, () -> filter.setCounterAt(0, 16));
    }

    private static int spareHighBits(CountingBloomFilter filter) {
        int usedBits = filter.counterCount() * filter.bitsPerCounter();
        int spare = (8 - (usedBits & 7)) & 7;
        if (spare == 0) {
            return 0;
        }
        byte[] payload = filter.payloadCopy();
        int mask = (0xff << (8 - spare)) & 0xff;
        return payload[payload.length - 1] & mask;
    }
}
