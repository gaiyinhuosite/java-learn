package io.github.gaiyinhuosite.lsm;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Objects;

/** One live key/value pair returned by {@link LsmStore#scan}. Both arrays are copies. */
public final class Entry {

    private final byte[] key;
    private final byte[] value;

    public Entry(byte[] key, byte[] value) {
        this.key = Arrays.copyOf(Objects.requireNonNull(key, "key"), key.length);
        this.value = Arrays.copyOf(Objects.requireNonNull(value, "value"), value.length);
    }

    public byte[] key() {
        return Arrays.copyOf(key, key.length);
    }

    public byte[] value() {
        return Arrays.copyOf(value, value.length);
    }

    @Override
    public boolean equals(Object obj) {
        if (!(obj instanceof Entry other)) {
            return false;
        }
        return Arrays.equals(key, other.key) && Arrays.equals(value, other.value);
    }

    @Override
    public int hashCode() {
        return 31 * Arrays.hashCode(key) + Arrays.hashCode(value);
    }

    @Override
    public String toString() {
        return new String(key, StandardCharsets.UTF_8) + "=" + new String(value, StandardCharsets.UTF_8);
    }
}
