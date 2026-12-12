package io.github.gaiyinhuosite.bloom;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class Murmur3Test {

    @Test
    void matchesTheGuavaX64_128Vectors() {
        assertHash(0, 0L, 0L, "");
        assertHash(0, 0x629942693e10f867L, 0x92db0b82baeb5347L, "hell");
        assertHash(1, 0xa78ddff5adae8d10L, 0x128900ef20900135L, "hello");
        assertHash(2, 0x8a486b23f422e826L, 0xf962a2c58947765fL, "hello ");
        assertHash(3, 0x2ea59f466f6bed8cL, 0xc610990acc428a17L, "hello w");
        assertHash(4, 0x79f6305a386c572cL, 0x46305aed3483b94eL, "hello wo");
        assertHash(5, 0xc2219d213ec1f1b5L, 0xa1d8e2e0a52785bdL, "hello wor");
        assertHash(0, 0xe34bbc7bbc071b6cL, 0x7a433ca9c49a9347L, "The quick brown fox jumps over the lazy dog");
        assertHash(0, 0x658ca970ff85269aL, 0x43fee3eaa68e5c3eL, "The quick brown fox jumps over the lazy cog");
    }

    private static void assertHash(int seed, long h1, long h2, String text) {
        long[] hash = Murmur3.hash128(text.getBytes(StandardCharsets.US_ASCII), seed);
        assertArrayEquals(new long[] {h1, h2}, hash);
    }
}
