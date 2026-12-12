package io.github.gaiyinhuosite.jsonq;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * A JSON object. Keys stay in insertion order. A missing key and a key whose value is
 * {@link JsonNull} are different: {@link #contains} is false only when the key is absent.
 */
public final class JsonObject implements JsonValue {

    private final Map<String, JsonValue> members;

    JsonObject(Map<String, JsonValue> members) {
        Map<String, JsonValue> copy = new LinkedHashMap<>();
        for (Map.Entry<String, JsonValue> entry : members.entrySet()) {
            copy.put(Objects.requireNonNull(entry.getKey(), "key"), Objects.requireNonNull(entry.getValue(), "value"));
        }
        // Map.copyOf does not keep insertion order, and its iteration order is salted.
        this.members = Collections.unmodifiableMap(copy);
    }

    public int size() {
        return members.size();
    }

    public boolean contains(String key) {
        return members.containsKey(key);
    }

    /** The value stored for {@code key}, or {@code null} when the key is absent. */
    public JsonValue get(String key) {
        return members.get(key);
    }

    public List<String> keys() {
        return List.copyOf(members.keySet());
    }

    public List<JsonValue> values() {
        return List.copyOf(members.values());
    }

    Map<String, JsonValue> members() {
        return members;
    }

    @Override
    public boolean equals(Object obj) {
        return obj instanceof JsonObject other && members.equals(other.members);
    }

    @Override
    public int hashCode() {
        return members.hashCode();
    }

    @Override
    public String toString() {
        return JsonWriter.compact(this);
    }
}
