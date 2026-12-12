package io.github.gaiyinhuosite.log;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** JSON values used by log lines and by the machine-readable report. No third-party parser. */
final class Json {

    private Json() {}

    static Object parse(String text) {
        Parser parser = new Parser(text);
        Object value = parser.parseValue();
        parser.skipWs();
        if (!parser.done()) {
            throw new IllegalArgumentException("trailing json at " + parser.index());
        }
        return value;
    }

    static String escape(String value) {
        StringBuilder out = new StringBuilder(value.length() + 8);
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
                    if (c < 0x20) {
                        out.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        return out.toString();
    }

    private static final class Parser {
        private final String text;
        private int i;

        private Parser(String text) {
            this.text = text == null ? "" : text;
        }

        private int index() {
            return i;
        }

        private boolean done() {
            return i >= text.length();
        }

        private Object parseValue() {
            skipWs();
            if (done()) {
                throw new IllegalArgumentException("unexpected end of json");
            }
            char c = text.charAt(i);
            if (c == '{') {
                return parseObject();
            }
            if (c == '[') {
                return parseArray();
            }
            if (c == '"') {
                return parseString();
            }
            if (c == 't') {
                return literal("true", Boolean.TRUE);
            }
            if (c == 'f') {
                return literal("false", Boolean.FALSE);
            }
            if (c == 'n') {
                return literal("null", null);
            }
            if (c == '-' || isDigit(c)) {
                return parseNumber();
            }
            throw new IllegalArgumentException("unexpected '" + c + "' at " + i);
        }

        private Map<String, Object> parseObject() {
            expect('{');
            Map<String, Object> map = new LinkedHashMap<>();
            skipWs();
            if (consume('}')) {
                return map;
            }
            while (true) {
                skipWs();
                if (done() || text.charAt(i) != '"') {
                    throw new IllegalArgumentException("json key at " + i);
                }
                String key = parseString();
                skipWs();
                expect(':');
                map.put(key, parseValue());
                skipWs();
                if (consume('}')) {
                    return map;
                }
                expect(',');
            }
        }

        private List<Object> parseArray() {
            expect('[');
            List<Object> list = new ArrayList<>();
            skipWs();
            if (consume(']')) {
                return list;
            }
            while (true) {
                list.add(parseValue());
                skipWs();
                if (consume(']')) {
                    return list;
                }
                expect(',');
            }
        }

        private String parseString() {
            expect('"');
            StringBuilder out = new StringBuilder();
            while (!done()) {
                char c = text.charAt(i++);
                if (c == '"') {
                    return out.toString();
                }
                if (c == '\\') {
                    out.append(escape());
                    continue;
                }
                if (c < 0x20) {
                    throw new IllegalArgumentException("raw control in string at " + (i - 1));
                }
                out.append(c);
            }
            throw new IllegalArgumentException("unterminated string");
        }

        private char escape() {
            if (done()) {
                throw new IllegalArgumentException("unterminated escape");
            }
            char c = text.charAt(i++);
            return switch (c) {
                case '"', '\\', '/' -> c;
                case 'b' -> '\b';
                case 'f' -> '\f';
                case 'n' -> '\n';
                case 'r' -> '\r';
                case 't' -> '\t';
                case 'u' -> hex4();
                default -> throw new IllegalArgumentException("bad escape \\" + c);
            };
        }

        private char hex4() {
            if (i + 4 > text.length()) {
                throw new IllegalArgumentException("short unicode escape");
            }
            int value = 0;
            for (int n = 0; n < 4; n++) {
                char c = text.charAt(i++);
                int digit = Character.digit(c, 16);
                if (digit < 0) {
                    throw new IllegalArgumentException("bad unicode escape");
                }
                value = (value << 4) + digit;
            }
            return (char) value;
        }

        private Object parseNumber() {
            int start = i;
            if (text.charAt(i) == '-') {
                i++;
                if (done() || !isDigit(text.charAt(i))) {
                    throw new IllegalArgumentException("bad number at " + start);
                }
            }
            if (text.charAt(i) == '0') {
                i++;
            } else if (isDigit(text.charAt(i))) {
                while (!done() && isDigit(text.charAt(i))) {
                    i++;
                }
            } else {
                throw new IllegalArgumentException("bad number at " + start);
            }
            boolean fractional = false;
            if (!done() && text.charAt(i) == '.') {
                fractional = true;
                i++;
                if (done() || !isDigit(text.charAt(i))) {
                    throw new IllegalArgumentException("bad fraction at " + start);
                }
                while (!done() && isDigit(text.charAt(i))) {
                    i++;
                }
            }
            if (!done() && (text.charAt(i) == 'e' || text.charAt(i) == 'E')) {
                fractional = true;
                i++;
                if (!done() && (text.charAt(i) == '+' || text.charAt(i) == '-')) {
                    i++;
                }
                if (done() || !isDigit(text.charAt(i))) {
                    throw new IllegalArgumentException("bad exponent at " + start);
                }
                while (!done() && isDigit(text.charAt(i))) {
                    i++;
                }
            }
            String token = text.substring(start, i);
            if (!fractional) {
                try {
                    return Long.parseLong(token);
                } catch (NumberFormatException ignored) {
                    return Double.parseDouble(token);
                }
            }
            return Double.parseDouble(token);
        }

        private Object literal(String word, Object value) {
            if (!text.startsWith(word, i)) {
                throw new IllegalArgumentException("expected " + word + " at " + i);
            }
            i += word.length();
            return value;
        }

        private void skipWs() {
            while (!done()) {
                char c = text.charAt(i);
                if (c != ' ' && c != '\n' && c != '\r' && c != '\t') {
                    return;
                }
                i++;
            }
        }

        private void expect(char c) {
            if (done() || text.charAt(i) != c) {
                throw new IllegalArgumentException("expected '" + c + "' at " + i);
            }
            i++;
        }

        private boolean consume(char c) {
            if (!done() && text.charAt(i) == c) {
                i++;
                return true;
            }
            return false;
        }

        private static boolean isDigit(char c) {
            return c >= '0' && c <= '9';
        }
    }
}
