package io.github.gaiyinhuosite.bloom;

import java.util.Arrays;
import java.util.Objects;

/** Owned copy of a {@code byte[]} key, with a cached hash, for maps and heavy-hitter sets. */
final class ByteKey {

    private final byte[] data;
    private final int hash;

    ByteKey(byte[] data) {
        this.data = Objects.requireNonNull(data, "data").clone();
        this.hash = Arrays.hashCode(this.data);
    }

    byte[] bytes() {
        return data;
    }

    @Override
    public boolean equals(Object obj) {
        return obj instanceof ByteKey other && Arrays.equals(data, other.data);
    }

    @Override
    public int hashCode() {
        return hash;
    }
}
