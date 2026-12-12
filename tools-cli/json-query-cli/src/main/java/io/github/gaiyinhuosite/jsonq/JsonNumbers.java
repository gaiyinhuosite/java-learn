package io.github.gaiyinhuosite.jsonq;

import java.math.BigDecimal;

/** RFC 8259 number scanner. The literal is preserved; a leading zero is rejected. */
final class JsonNumbers {

    private JsonNumbers() {}

    static String scan(Cursor cursor) {
        int start = cursor.index();
        int startLine = cursor.line();
        int startColumn = cursor.column();
        if (!cursor.done() && cursor.peek() == '-') {
            cursor.bump();
        }
        if (cursor.done() || !isDigit(cursor.peek())) {
            throw cursor.failAt(startLine, startColumn, "invalid number");
        }
        if (cursor.peek() == '0') {
            cursor.bump();
            if (!cursor.done() && isDigit(cursor.peek())) {
                throw cursor.failAt(startLine, startColumn, "leading zero");
            }
        } else {
            while (!cursor.done() && isDigit(cursor.peek())) {
                cursor.bump();
            }
        }
        if (!cursor.done() && cursor.peek() == '.') {
            cursor.bump();
            if (cursor.done() || !isDigit(cursor.peek())) {
                throw cursor.fail("invalid number");
            }
            while (!cursor.done() && isDigit(cursor.peek())) {
                cursor.bump();
            }
        }
        if (!cursor.done() && (cursor.peek() == 'e' || cursor.peek() == 'E')) {
            cursor.bump();
            if (!cursor.done() && (cursor.peek() == '+' || cursor.peek() == '-')) {
                cursor.bump();
            }
            if (cursor.done() || !isDigit(cursor.peek())) {
                throw cursor.fail("invalid number");
            }
            while (!cursor.done() && isDigit(cursor.peek())) {
                cursor.bump();
            }
        }
        String literal = cursor.text().substring(start, cursor.index());
        try {
            new BigDecimal(literal);
        } catch (NumberFormatException failure) {
            throw cursor.failAt(startLine, startColumn, "invalid number");
        }
        return literal;
    }

    private static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }
}
