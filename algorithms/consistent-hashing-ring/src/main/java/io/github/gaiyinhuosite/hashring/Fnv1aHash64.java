package io.github.gaiyinhuosite.hashring;

import java.nio.charset.StandardCharsets;
import java.util.Objects;

/** FNV-1a 64-bit, over the UTF-8 bytes of the input. */
public final class Fnv1aHash64 implements HashFunction {

    public static final Fnv1aHash64 INSTANCE = new Fnv1aHash64();

    private static final long OFFSET = 0xcbf29ce484222325L;
    private static final long PRIME = 0x100000001b3L;

    public Fnv1aHash64() {
    }

    @Override
    public long hash(String input) {
        Objects.requireNonNull(input, "input");
        long hash = OFFSET;
        for (byte value : input.getBytes(StandardCharsets.UTF_8)) {
            hash ^= value & 0xffL;
            hash *= PRIME;
        }
        return hash;
    }
}
