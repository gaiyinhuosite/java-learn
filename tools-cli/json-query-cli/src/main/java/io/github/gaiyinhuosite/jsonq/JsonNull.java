package io.github.gaiyinhuosite.jsonq;

/** The JSON literal {@code null}. */
public final class JsonNull implements JsonValue {

    public static final JsonNull INSTANCE = new JsonNull();

    private JsonNull() {}

    @Override
    public boolean equals(Object obj) {
        return obj instanceof JsonNull;
    }

    @Override
    public int hashCode() {
        return 0;
    }

    @Override
    public String toString() {
        return JsonWriter.compact(this);
    }
}
