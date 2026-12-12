package io.github.gaiyinhuosite.jsonq;

/** Shared string decoding for JSON documents and for quoted JSONPath names. */
final class JsonText {

    private JsonText() {}

    /**
     * Reads a quoted string. {@code cursor} sits on the opening quote. The quote character is
     * {@code quote}, so path expressions can use single quotes. {@code \'} is accepted only inside
     * single quotes; every other escape is the RFC 8259 set. A high surrogate escape followed by a
     * low surrogate escape becomes one supplementary character.
     */
    static String readString(Cursor cursor, char quote) {
        int startLine = cursor.line();
        int startColumn = cursor.column();
        if (cursor.done() || cursor.peek() != quote) {
            throw cursor.fail("expected string");
        }
        cursor.bump();
        StringBuilder out = new StringBuilder();
        while (!cursor.done()) {
            char c = cursor.peek();
            if (c == quote) {
                cursor.bump();
                return out.toString();
            }
            if (c == '\\') {
                int escLine = cursor.line();
                int escColumn = cursor.column();
                cursor.bump();
                appendEscape(cursor, out, quote, escLine, escColumn);
                continue;
            }
            if (c < 0x20) {
                throw cursor.fail("unescaped control character");
            }
            out.append(cursor.bump());
        }
        throw cursor.failAt(startLine, startColumn, "unterminated string");
    }

    static String display(char c) {
        return switch (c) {
            case '\n' -> "'\\n'";
            case '\r' -> "'\\r'";
            case '\t' -> "'\\t'";
            case '\'' -> "'\\''";
            case '\\' -> "'\\\\'";
            default -> {
                if (c < 0x20 || c == 0x7f) {
                    yield "'\\u" + hex4(c) + "'";
                }
                yield "'" + c + "'";
            }
        };
    }

    static String hex4(char c) {
        char[] digits = {'0', '1', '2', '3', '4', '5', '6', '7', '8', '9', 'a', 'b', 'c', 'd', 'e', 'f'};
        return new String(new char[] {
            digits[(c >>> 12) & 0xf],
            digits[(c >>> 8) & 0xf],
            digits[(c >>> 4) & 0xf],
            digits[c & 0xf]
        });
    }

    private static void appendEscape(Cursor cursor, StringBuilder out, char quote, int escLine, int escColumn) {
        if (cursor.done()) {
            throw cursor.failAt(escLine, escColumn, "unterminated escape");
        }
        char c = cursor.bump();
        switch (c) {
            case '"', '\\', '/' -> out.append(c);
            case 'b' -> out.append('\b');
            case 'f' -> out.append('\f');
            case 'n' -> out.append('\n');
            case 'r' -> out.append('\r');
            case 't' -> out.append('\t');
            case '\'' -> {
                if (quote != '\'') {
                    throw cursor.failAt(escLine, escColumn, "invalid escape");
                }
                out.append('\'');
            }
            case 'u' -> appendUnicode(cursor, out, escLine, escColumn);
            default -> throw cursor.failAt(escLine, escColumn, "invalid escape");
        }
    }

    private static void appendUnicode(Cursor cursor, StringBuilder out, int escLine, int escColumn) {
        int code = readHex4(cursor, escLine, escColumn);
        if (Character.isHighSurrogate((char) code) && cursor.startsWith("\\u")) {
            int savedIndex = cursor.index();
            int savedLine = cursor.line();
            int savedColumn = cursor.column();
            cursor.bump();
            cursor.bump();
            int low = readHex4(cursor, savedLine, savedColumn);
            if (Character.isLowSurrogate((char) low)) {
                out.append(Character.toChars(Character.toCodePoint((char) code, (char) low)));
                return;
            }
            cursor.restore(savedIndex, savedLine, savedColumn);
        }
        out.append((char) code);
    }

    private static int readHex4(Cursor cursor, int escLine, int escColumn) {
        int value = 0;
        for (int n = 0; n < 4; n++) {
            if (cursor.done()) {
                throw cursor.failAt(escLine, escColumn, "short unicode escape");
            }
            int digit = Character.digit(cursor.bump(), 16);
            if (digit < 0) {
                throw cursor.failAt(escLine, escColumn, "bad unicode escape");
            }
            value = (value << 4) + digit;
        }
        return value;
    }
}
