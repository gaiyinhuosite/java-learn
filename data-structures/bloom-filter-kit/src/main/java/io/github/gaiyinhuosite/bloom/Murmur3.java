package io.github.gaiyinhuosite.bloom;

import java.util.Objects;

/**
 * MurmurHash3 x64 128-bit (Austin Appleby, public domain).
 *
 * <p>The two result words are the {@code h1} and {@code h2} values from the reference
 * implementation, which is the split a Kirsch-Mitzenmacher construction uses as its pair of
 * hashes. Blocks and the tail are little-endian, matching the SMHasher / Guava vectors.
 */
final class Murmur3 {

    private static final long C1 = 0x87c37b91114253d5L;
    private static final long C2 = 0x4cf5ad432745937fL;

    private Murmur3() {
    }

    static long[] hash128(byte[] data, int seed) {
        Objects.requireNonNull(data, "data");
        long h1 = Integer.toUnsignedLong(seed);
        long h2 = h1;
        int length = data.length;
        int blocks = length >>> 4;
        int offset = 0;
        for (int i = 0; i < blocks; i++) {
            long k1 = getLongLe(data, offset);
            long k2 = getLongLe(data, offset + 8);
            offset += 16;

            k1 *= C1;
            k1 = Long.rotateLeft(k1, 31);
            k1 *= C2;
            h1 ^= k1;
            h1 = Long.rotateLeft(h1, 27);
            h1 += h2;
            h1 = h1 * 5 + 0x52dce729L;

            k2 *= C2;
            k2 = Long.rotateLeft(k2, 33);
            k2 *= C1;
            h2 ^= k2;
            h2 = Long.rotateLeft(h2, 31);
            h2 += h1;
            h2 = h2 * 5 + 0x38495ab5L;
        }

        long k1 = 0L;
        long k2 = 0L;
        int remaining = length - offset;
        if (remaining >= 15) {
            k2 ^= (data[offset + 14] & 0xffL) << 48;
        }
        if (remaining >= 14) {
            k2 ^= (data[offset + 13] & 0xffL) << 40;
        }
        if (remaining >= 13) {
            k2 ^= (data[offset + 12] & 0xffL) << 32;
        }
        if (remaining >= 12) {
            k2 ^= (data[offset + 11] & 0xffL) << 24;
        }
        if (remaining >= 11) {
            k2 ^= (data[offset + 10] & 0xffL) << 16;
        }
        if (remaining >= 10) {
            k2 ^= (data[offset + 9] & 0xffL) << 8;
        }
        if (remaining >= 9) {
            k2 ^= data[offset + 8] & 0xffL;
            k2 *= C2;
            k2 = Long.rotateLeft(k2, 33);
            k2 *= C1;
            h2 ^= k2;
        }
        if (remaining >= 8) {
            k1 ^= (data[offset + 7] & 0xffL) << 56;
        }
        if (remaining >= 7) {
            k1 ^= (data[offset + 6] & 0xffL) << 48;
        }
        if (remaining >= 6) {
            k1 ^= (data[offset + 5] & 0xffL) << 40;
        }
        if (remaining >= 5) {
            k1 ^= (data[offset + 4] & 0xffL) << 32;
        }
        if (remaining >= 4) {
            k1 ^= (data[offset + 3] & 0xffL) << 24;
        }
        if (remaining >= 3) {
            k1 ^= (data[offset + 2] & 0xffL) << 16;
        }
        if (remaining >= 2) {
            k1 ^= (data[offset + 1] & 0xffL) << 8;
        }
        if (remaining >= 1) {
            k1 ^= data[offset] & 0xffL;
            k1 *= C1;
            k1 = Long.rotateLeft(k1, 31);
            k1 *= C2;
            h1 ^= k1;
        }

        h1 ^= length;
        h2 ^= length;
        h1 += h2;
        h2 += h1;
        h1 = fmix64(h1);
        h2 = fmix64(h2);
        h1 += h2;
        h2 += h1;
        return new long[] {h1, h2};
    }

    private static long getLongLe(byte[] data, int offset) {
        return (data[offset] & 0xffL)
                | ((data[offset + 1] & 0xffL) << 8)
                | ((data[offset + 2] & 0xffL) << 16)
                | ((data[offset + 3] & 0xffL) << 24)
                | ((data[offset + 4] & 0xffL) << 32)
                | ((data[offset + 5] & 0xffL) << 40)
                | ((data[offset + 6] & 0xffL) << 48)
                | ((data[offset + 7] & 0xffL) << 56);
    }

    private static long fmix64(long value) {
        long mixed = value;
        mixed ^= mixed >>> 33;
        mixed *= 0xff51afd7ed558ccdL;
        mixed ^= mixed >>> 33;
        mixed *= 0xc4ceb9fe1a85ec53L;
        mixed ^= mixed >>> 33;
        return mixed;
    }
}
