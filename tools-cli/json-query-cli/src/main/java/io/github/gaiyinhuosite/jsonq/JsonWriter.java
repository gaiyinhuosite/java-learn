package io.github.gaiyinhuosite.jsonq;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Serializes a value. Compact output has no insignificant whitespace. Pretty output breaks after
 * {@code {}}, {@code []}, and commas, and indents with {@code indent} spaces per level. Empty
 * containers stay on one line. {@code sortKeys} orders object keys by UTF-16 code unit
 * ({@link String#compareTo}) at every level. Number literals are written unchanged.
 */
public final class JsonWriter {

    private final boolean pretty;
    private final int indent;
    private final boolean sortKeys;

    public JsonWriter(boolean pretty, int indent, boolean sortKeys) {
        if (indent < 0) {
            throw new IllegalArgumentException("indent must be >= 0");
        }
        this.pretty = pretty;
        this.indent = indent;
        this.sortKeys = sortKeys;
    }

    public static String compact(JsonValue value) {
        return new JsonWriter(false, 2, false).write(value);
    }

    public String write(JsonValue value) {
        Objects.requireNonNull(value, "value");
        StringBuilder out = new StringBuilder();
        append(out, value, 0);
        return out.toString();
    }

    private void append(StringBuilder out, JsonValue value, int depth) {
        if (value instanceof JsonNull) {
            out.append("null");
        } else if (value instanceof JsonBoolean bool) {
            out.append(bool.value() ? "true" : "false");
        } else if (value instanceof JsonNumber number) {
            out.append(number.literal());
        } else if (value instanceof JsonString string) {
            appendString(out, string.value());
        } else if (value instanceof JsonArray array) {
            appendArray(out, array, depth);
        } else if (value instanceof JsonObject object) {
            appendObject(out, object, depth);
        } else {
            throw new IllegalStateException("unknown json value");
        }
    }

    private void appendObject(StringBuilder out, JsonObject object, int depth) {
        List<String> keys = new ArrayList<>(object.members().keySet());
        if (sortKeys) {
            Collections.sort(keys);
        }
        if (keys.isEmpty()) {
            out.append("{}");
            return;
        }
        if (!pretty) {
            out.append('{');
            for (int i = 0; i < keys.size(); i++) {
                if (i > 0) {
                    out.append(',');
                }
                appendString(out, keys.get(i));
                out.append(':');
                append(out, object.get(keys.get(i)), depth + 1);
            }
            out.append('}');
            return;
        }
        out.append("{\n");
        for (int i = 0; i < keys.size(); i++) {
            pad(out, depth + 1);
            appendString(out, keys.get(i));
            out.append(": ");
            append(out, object.get(keys.get(i)), depth + 1);
            if (i + 1 < keys.size()) {
                out.append(',');
            }
            out.append('\n');
        }
        pad(out, depth);
        out.append('}');
    }

    private void appendArray(StringBuilder out, JsonArray array, int depth) {
        if (array.size() == 0) {
            out.append("[]");
            return;
        }
        if (!pretty) {
            out.append('[');
            for (int i = 0; i < array.size(); i++) {
                if (i > 0) {
                    out.append(',');
                }
                append(out, array.get(i), depth + 1);
            }
            out.append(']');
            return;
        }
        out.append("[\n");
        for (int i = 0; i < array.size(); i++) {
            pad(out, depth + 1);
            append(out, array.get(i), depth + 1);
            if (i + 1 < array.size()) {
                out.append(',');
            }
            out.append('\n');
        }
        pad(out, depth);
        out.append(']');
    }

    private void pad(StringBuilder out, int depth) {
        int count = depth * indent;
        for (int i = 0; i < count; i++) {
            out.append(' ');
        }
    }

    private static void appendString(StringBuilder out, String value) {
        out.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\b' -> out.append("\\b");
                case '\f' -> out.append("\\f");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (Character.isHighSurrogate(c)
                            && i + 1 < value.length()
                            && Character.isLowSurrogate(value.charAt(i + 1))) {
                        out.append(c);
                        out.append(value.charAt(++i));
                    } else if (c < 0x20 || Character.isSurrogate(c)) {
                        out.append("\\u").append(JsonText.hex4(c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        out.append('"');
    }
}
