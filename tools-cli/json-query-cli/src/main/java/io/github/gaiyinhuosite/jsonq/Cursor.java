package io.github.gaiyinhuosite.jsonq;

/** A line and column cursor over a UTF-16 string. Columns count Java {@code char}s, starting at 1. */
final class Cursor {

    private final String text;
    private int index;
    private int line = 1;
    private int column = 1;

    Cursor(String text) {
        this.text = text;
    }

    String text() {
        return text;
    }

    int index() {
        return index;
    }

    int line() {
        return line;
    }

    int column() {
        return column;
    }

    boolean done() {
        return index >= text.length();
    }

    char peek() {
        if (done()) {
            throw new IllegalStateException("peek past end");
        }
        return text.charAt(index);
    }

    boolean startsWith(String prefix) {
        return text.startsWith(prefix, index);
    }

    char bump() {
        if (done()) {
            throw new IllegalStateException("bump past end");
        }
        char c = text.charAt(index++);
        if (c == '\n') {
            line++;
            column = 1;
        } else if (c == '\r') {
            if (!done() && text.charAt(index) == '\n') {
                index++;
            }
            line++;
            column = 1;
        } else {
            column++;
        }
        return c;
    }

    void restore(int savedIndex, int savedLine, int savedColumn) {
        this.index = savedIndex;
        this.line = savedLine;
        this.column = savedColumn;
    }

    void skipWs() {
        while (!done()) {
            char c = peek();
            if (c != ' ' && c != '\t' && c != '\n' && c != '\r') {
                return;
            }
            bump();
        }
    }

    JsonException fail(String detail) {
        return new JsonException(line, column, detail);
    }

    JsonException failAt(int atLine, int atColumn, String detail) {
        return new JsonException(atLine, atColumn, detail);
    }
}
