package io.github.gaiyinhuosite.lsm;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Bloom filter with independent MurmurHash3 positions. A {@code false} answer means the key was
 * never inserted. A {@code true} answer can be a false positive.
 */
final class BloomFilter {

    private static final int SEED_A = 0x9747b28c;
    private static final int SEED_B = 0x5bd1e995;
    private static final int C1 = 0xcc9e2d51;
    private static final int C2 = 0x1b873593;

    private final int bitCount;
    private final int hashCount;
    private final byte[] bits;

    private BloomFilter(int bitCount, int hashCount, byte[] bits) {
        this.bitCount = bitCount;
        this.hashCount = hashCount;
        this.bits = bits;
    }

    static BloomFilter create(int expectedKeys, int bitsPerKey) {
        if (expectedKeys < 1) {
            throw new IllegalArgumentException("expectedKeys");
        }
        long rawBits = (long) expectedKeys * bitsPerKey;
        if (rawBits < 64) {
            rawBits = 64;
        }
        if (rawBits > Integer.MAX_VALUE - 7) {
            throw new IllegalArgumentException("bloom filter is too large");
        }
        int bitCount = ((int) rawBits + 7) & ~7;
        int hashCount = (int) Math.round(bitsPerKey * Math.log(2.0d));
        if (hashCount < 1) {
            hashCount = 1;
        }
        return new BloomFilter(bitCount, hashCount, new byte[bitCount / 8]);
    }

    static BloomFilter fromBytes(byte[] encoded) {
        if (encoded.length < 12) {
            throw new LsmException("truncated bloom filter");
        }
        int stored = ByteBuffer.wrap(encoded, encoded.length - 4, 4).order(ByteOrder.BIG_ENDIAN).getInt();
        if (stored != Checksums.crc32(encoded, 0, encoded.length - 4)) {
            throw new LsmException("bloom filter checksum mismatch");
        }
        ByteBuffer body = ByteBuffer.wrap(encoded, 0, encoded.length - 4).order(ByteOrder.BIG_ENDIAN);
        int bitCount = body.getInt();
        int hashCount = body.getInt();
        int byteLength = body.remaining();
        if (bitCount <= 0 || (bitCount & 7) != 0 || byteLength != bitCount / 8) {
            throw new LsmException("bloom filter bit length");
        }
        if (hashCount < 1 || hashCount > 32) {
            throw new LsmException("bloom filter hash count");
        }
        byte[] bits = new byte[byteLength];
        body.get(bits);
        return new BloomFilter(bitCount, hashCount, bits);
    }

    void add(byte[] key) {
        long first = Integer.toUnsignedLong(murmur3(key, SEED_A));
        long second = Integer.toUnsignedLong(murmur3(key, SEED_B));
        if ((second & 1L) == 0L) {
            second++;
        }
        for (int i = 0; i < hashCount; i++) {
            set(bit(first, second, i));
        }
    }

    boolean mightContain(byte[] key) {
        long first = Integer.toUnsignedLong(murmur3(key, SEED_A));
        long second = Integer.toUnsignedLong(murmur3(key, SEED_B));
        if ((second & 1L) == 0L) {
            second++;
        }
        for (int i = 0; i < hashCount; i++) {
            if (!test(bit(first, second, i))) {
                return false;
            }
        }
        return true;
    }

    byte[] toBytes() {
        int body = 8 + bits.length;
        ByteBuffer buffer = ByteBuffer.allocate(body + 4).order(ByteOrder.BIG_ENDIAN);
        buffer.putInt(bitCount);
        buffer.putInt(hashCount);
        buffer.put(bits);
        buffer.putInt(Checksums.crc32(buffer.array(), 0, body));
        return buffer.array();
    }

    private int bit(long first, long second, int index) {
        return (int) ((first + (long) index * second) % bitCount);
    }

    private void set(int bit) {
        bits[bit >>> 3] |= (byte) (1 << (bit & 7));
    }

    private boolean test(int bit) {
        return (bits[bit >>> 3] & (1 << (bit & 7))) != 0;
    }

    /** MurmurHash3 32-bit, little-endian blocks, public-domain mixing constants. */
    static int murmur3(byte[] data, int seed) {
        int hash = seed;
        int index = 0;
        while (index + 4 <= data.length) {
            int block = (data[index] & 0xff)
                    | ((data[index + 1] & 0xff) << 8)
                    | ((data[index + 2] & 0xff) << 16)
                    | ((data[index + 3] & 0xff) << 24);
            block *= C1;
            block = Integer.rotateLeft(block, 15);
            block *= C2;
            hash ^= block;
            hash = Integer.rotateLeft(hash, 13);
            hash = hash * 5 + 0xe6546b64;
            index += 4;
        }
        int tail = 0;
        int remaining = data.length - index;
        if (remaining >= 3) {
            tail ^= (data[index + 2] & 0xff) << 16;
        }
        if (remaining >= 2) {
            tail ^= (data[index + 1] & 0xff) << 8;
        }
        if (remaining >= 1) {
            tail ^= data[index] & 0xff;
            tail *= C1;
            tail = Integer.rotateLeft(tail, 15);
            tail *= C2;
            hash ^= tail;
        }
        hash ^= data.length;
        hash ^= hash >>> 16;
        hash *= 0x85ebca6b;
        hash ^= hash >>> 13;
        hash *= 0xc2b2ae35;
        hash ^= hash >>> 16;
        return hash;
    }
}
