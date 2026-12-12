package io.github.gaiyinhuosite.hashring;

import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * Low 64 bits of MurmurHash3 x64 128 (the {@code h1} half). The input is UTF-8.
 *
 * <p>Seed 0 matches the usual default. {@link #INSTANCE} uses that seed.
 */
public final class Murmur3Hash64 implements HashFunction {

    public static final Murmur3Hash64 INSTANCE = new Murmur3Hash64(0);

    private static final long C1 = 0x87c37b91114253d5L;
    private static final long C2 = 0x4cf5ad432745937fL;

    private final int seed;

    public Murmur3Hash64() {
        this(0);
    }

    public Murmur3Hash64(int seed) {
        this.seed = seed;
    }

    @Override
    public long hash(String input) {
        Objects.requireNonNull(input, "input");
        byte[] data = input.getBytes(StandardCharsets.UTF_8);
        int length = data.length;
        long h1 = seed & 0xffffffffL;
        long h2 = seed & 0xffffffffL;

        int blocks = length / 16;
        for (int i = 0; i < blocks; i++) {
            int offset = i * 16;
            long k1 = littleEndianLong(data, offset);
            long k2 = littleEndianLong(data, offset + 8);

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
        int tail = length & 15;
        int base = blocks * 16;
        if (tail >= 15) {
            k2 ^= (data[base + 14] & 0xffL) << 48;
        }
        if (tail >= 14) {
            k2 ^= (data[base + 13] & 0xffL) << 40;
        }
        if (tail >= 13) {
            k2 ^= (data[base + 12] & 0xffL) << 32;
        }
        if (tail >= 12) {
            k2 ^= (data[base + 11] & 0xffL) << 24;
        }
        if (tail >= 11) {
            k2 ^= (data[base + 10] & 0xffL) << 16;
        }
        if (tail >= 10) {
            k2 ^= (data[base + 9] & 0xffL) << 8;
        }
        if (tail >= 9) {
            k2 ^= data[base + 8] & 0xffL;
            k2 *= C2;
            k2 = Long.rotateLeft(k2, 33);
            k2 *= C1;
            h2 ^= k2;
        }
        if (tail >= 8) {
            k1 ^= (data[base + 7] & 0xffL) << 56;
        }
        if (tail >= 7) {
            k1 ^= (data[base + 6] & 0xffL) << 48;
        }
        if (tail >= 6) {
            k1 ^= (data[base + 5] & 0xffL) << 40;
        }
        if (tail >= 5) {
            k1 ^= (data[base + 4] & 0xffL) << 32;
        }
        if (tail >= 4) {
            k1 ^= (data[base + 3] & 0xffL) << 24;
        }
        if (tail >= 3) {
            k1 ^= (data[base + 2] & 0xffL) << 16;
        }
        if (tail >= 2) {
            k1 ^= (data[base + 1] & 0xffL) << 8;
        }
        if (tail >= 1) {
            k1 ^= data[base] & 0xffL;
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
        return h1;
    }

    private static long fmix64(long value) {
        value ^= value >>> 33;
        value *= 0xff51afd7ed558ccdL;
        value ^= value >>> 33;
        value *= 0xc4ceb9fe1a85ec53L;
        value ^= value >>> 33;
        return value;
    }

    private static long littleEndianLong(byte[] data, int offset) {
        long value = 0L;
        for (int i = 0; i < 8; i++) {
            value |= (data[offset + i] & 0xffL) << (8 * i);
        }
        return value;
    }
}
