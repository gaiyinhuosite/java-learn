package io.github.gaiyinhuosite.lsm;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.junit.jupiter.api.Test;

class BloomFilterTest {

    @Test
    void rejectsKeysThatWereNotInsertedAndKeepsEveryInsertedKey() {
        int inserted = 2_000;
        BloomFilter filter = BloomFilter.create(inserted, 10);
        for (int i = 0; i < inserted; i++) {
            filter.add(key(i));
        }
        for (int i = 0; i < inserted; i++) {
            assertTrue(filter.mightContain(key(i)), "false negative at " + i);
        }

        int probes = 20_000;
        int falsePositives = 0;
        for (int i = 0; i < probes; i++) {
            if (filter.mightContain(key(inserted + i))) {
                falsePositives++;
            }
        }
        double rate = falsePositives / (double) probes;
        assertTrue(rate < 0.03d, "false positive rate " + rate);
    }

    @Test
    void roundTripsThroughTheChecksummedEncoding() {
        BloomFilter filter = BloomFilter.create(100, 10);
        filter.add(key(1));
        filter.add(key(2));
        BloomFilter restored = BloomFilter.fromBytes(filter.toBytes());
        assertTrue(restored.mightContain(key(1)));
        assertTrue(restored.mightContain(key(2)));
        assertFalse(restored.mightContain(key(3)));
    }

    @Test
    void rejectsADamagedEncoding() {
        byte[] encoded = BloomFilter.create(32, 10).toBytes();
        encoded[8] ^= 0x01;
        assertThrows(LsmException.class, () -> BloomFilter.fromBytes(encoded));
    }

    private static byte[] key(int value) {
        return ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(value).array();
    }
}
