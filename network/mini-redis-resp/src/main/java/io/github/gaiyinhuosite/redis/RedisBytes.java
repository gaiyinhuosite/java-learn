package io.github.gaiyinhuosite.redis;

import java.nio.charset.StandardCharsets;

/** Byte helpers for protocol tokens. Keys and values stay raw {@code byte[]} elsewhere. */
final class RedisBytes {

    private RedisBytes() {}

    static byte[] ascii(String text) {
        return text.getBytes(StandardCharsets.US_ASCII);
    }

    static String latin1(byte[] raw) {
        return new String(raw, StandardCharsets.ISO_8859_1);
    }
}
