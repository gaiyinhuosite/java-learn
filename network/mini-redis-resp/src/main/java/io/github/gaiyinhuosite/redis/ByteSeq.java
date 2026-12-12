package io.github.gaiyinhuosite.redis;

import java.util.Arrays;

/** Map key for raw Redis bytes. Equality is the byte contents, not array identity. */
final class ByteSeq {

    private final byte[] data;
    private final int hash;

    private ByteSeq(byte[] data) {
        this.data = data;
        this.hash = Arrays.hashCode(data);
    }

    static ByteSeq copyOf(byte[] raw) {
        return new ByteSeq(Arrays.copyOf(raw, raw.length));
    }

    byte[] bytes() {
        return data;
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof ByteSeq other)) {
            return false;
        }
        return Arrays.equals(data, other.data);
    }

    @Override
    public int hashCode() {
        return hash;
    }
}
