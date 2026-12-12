package io.github.gaiyinhuosite.jsonq;

import java.io.Serial;

/**
 * A JSON document or a JSONPath expression is not valid. {@link #getMessage()} is
 * {@code line:column: detail}, with both numbers starting at 1.
 */
public final class JsonException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    private final int line;
    private final int column;

    public JsonException(int line, int column, String detail) {
        super(line + ":" + column + ": " + detail);
        if (line < 1 || column < 1) {
            throw new IllegalArgumentException("line and column start at 1");
        }
        if (detail == null || detail.isEmpty()) {
            throw new IllegalArgumentException("detail");
        }
        this.line = line;
        this.column = column;
    }

    public int line() {
        return line;
    }

    public int column() {
        return column;
    }
}
