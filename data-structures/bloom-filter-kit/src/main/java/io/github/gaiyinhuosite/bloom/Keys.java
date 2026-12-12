package io.github.gaiyinhuosite.bloom;

import java.nio.ByteBuffer;

/** Fixed-width keys used by the demo and the tests. */
final class Keys {

    private Keys() {
    }

    static byte[] ofLong(long value) {
        return ByteBuffer.allocate(Long.BYTES).putLong(value).array();
    }

    static long toLong(byte[] data) {
        return ByteBuffer.wrap(data).getLong();
    }
}
