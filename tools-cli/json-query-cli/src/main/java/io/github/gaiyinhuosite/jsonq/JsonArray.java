package io.github.gaiyinhuosite.jsonq;

import java.util.List;
import java.util.Objects;

/** A JSON array. Element order is the document order. */
public final class JsonArray implements JsonValue {

    private final List<JsonValue> elements;

    JsonArray(List<JsonValue> elements) {
        this.elements = List.copyOf(elements);
    }

    public int size() {
        return elements.size();
    }

    public JsonValue get(int index) {
        return elements.get(index);
    }

    public List<JsonValue> elements() {
        return elements;
    }

    @Override
    public boolean equals(Object obj) {
        return obj instanceof JsonArray other && elements.equals(other.elements);
    }

    @Override
    public int hashCode() {
        return elements.hashCode();
    }

    @Override
    public String toString() {
        return JsonWriter.compact(this);
    }
}
