package io.github.gaiyinhuosite.jsonq;

/** Hand-written scanner for one RFC 8259 document. Whitespace is space, tab, LF, and CR only. */
final class JsonLexer {

    private final Cursor cursor;

    JsonLexer(String text) {
        this.cursor = new Cursor(text);
    }

    JsonToken next() {
        cursor.skipWs();
        int line = cursor.line();
        int column = cursor.column();
        if (cursor.done()) {
            return new JsonToken(JsonToken.Kind.EOF, "", line, column);
        }
        char c = cursor.peek();
        return switch (c) {
            case '{' -> symbol(JsonToken.Kind.LBRACE, line, column);
            case '}' -> symbol(JsonToken.Kind.RBRACE, line, column);
            case '[' -> symbol(JsonToken.Kind.LBRACKET, line, column);
            case ']' -> symbol(JsonToken.Kind.RBRACKET, line, column);
            case ':' -> symbol(JsonToken.Kind.COLON, line, column);
            case ',' -> symbol(JsonToken.Kind.COMMA, line, column);
            case '"' -> new JsonToken(JsonToken.Kind.STRING, JsonText.readString(cursor, '"'), line, column);
            case 't' -> keyword("true", JsonToken.Kind.TRUE, line, column);
            case 'f' -> keyword("false", JsonToken.Kind.FALSE, line, column);
            case 'n' -> keyword("null", JsonToken.Kind.NULL, line, column);
            case '-', '0', '1', '2', '3', '4', '5', '6', '7', '8', '9' ->
                    new JsonToken(JsonToken.Kind.NUMBER, JsonNumbers.scan(cursor), line, column);
            default -> throw cursor.fail("unexpected character " + JsonText.display(c));
        };
    }

    private JsonToken symbol(JsonToken.Kind kind, int line, int column) {
        cursor.bump();
        return new JsonToken(kind, "", line, column);
    }

    private JsonToken keyword(String word, JsonToken.Kind kind, int line, int column) {
        for (int i = 0; i < word.length(); i++) {
            if (cursor.done() || cursor.peek() != word.charAt(i)) {
                throw cursor.failAt(line, column, "invalid literal");
            }
            cursor.bump();
        }
        if (!cursor.done() && isLiteralContinue(cursor.peek())) {
            throw cursor.failAt(line, column, "invalid literal");
        }
        return new JsonToken(kind, word, line, column);
    }

    private static boolean isLiteralContinue(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '_';
    }
}
