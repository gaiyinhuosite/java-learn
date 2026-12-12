package io.github.gaiyinhuosite.jsonq;

import java.util.Objects;

/** A JSON string. The value is decoded: escapes and surrogate pairs are already resolved. */
public final class JsonString implements JsonValue {

    private final String value;

    public JsonString(String value) {
        this.value = Objects.requireNonNull(value, "value");
    }

    public String value() {
        return value;
    }

    @Override
    public boolean equals(Object obj) {
        return obj instanceof JsonString other && value.equals(other.value);
    }

    @Override
    public int hashCode() {
        return value.hashCode();
    }

    @Override
    public String toString() {
        return JsonWriter.compact(this);
    }
}
