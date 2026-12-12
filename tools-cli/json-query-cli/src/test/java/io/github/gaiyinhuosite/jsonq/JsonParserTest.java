package io.github.gaiyinhuosite.jsonq;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class JsonParserTest {

    private final JsonParser parser = new JsonParser();

    @Test
    void parsesScalarsAndContainers() {
        assertEquals(JsonNull.INSTANCE, parser.parse("null"));
        assertEquals(JsonBoolean.TRUE, parser.parse("true"));
        assertEquals(JsonBoolean.FALSE, parser.parse("false"));
        assertEquals(new JsonString("hi"), parser.parse("\"hi\""));
        assertEquals(JsonNumber.of("0"), parser.parse("0"));
        assertTrue(parser.parse("[]") instanceof JsonArray array && array.size() == 0);
        assertTrue(parser.parse("{}") instanceof JsonObject object && object.size() == 0);

        JsonObject object = (JsonObject) parser.parse(" { \"a\" : [ 1 , { \"b\" : false } , null ] } ");
        assertEquals(List.of("a"), object.keys());
        JsonArray array = (JsonArray) object.get("a");
        assertEquals(JsonNumber.of("1"), array.get(0));
        assertEquals(JsonBoolean.FALSE, ((JsonObject) array.get(1)).get("b"));
        assertEquals(JsonNull.INSTANCE, array.get(2));
        assertFalse(object.contains("missing"));
        assertTrue(parser.parse("{\"n\":null}") instanceof JsonObject withNull && withNull.contains("n"));
    }

    @Test
    void numbersKeepTheirLiteralAndCompareExactly() {
        JsonNumber fraction = (JsonNumber) parser.parse("1.50");
        JsonNumber exponent = (JsonNumber) parser.parse("1e+2");
        JsonNumber negativeZero = (JsonNumber) parser.parse("-0");
        String big = "1" + "0".repeat(40);
        JsonNumber huge = (JsonNumber) parser.parse(big);

        assertEquals("1.50", fraction.literal());
        assertEquals(new BigDecimal("1.50"), fraction.decimal());
        assertEquals("1e+2", exponent.literal());
        assertEquals(0, exponent.decimal().compareTo(new BigDecimal("100")));
        assertEquals("-0", negativeZero.literal());
        assertEquals(big, huge.literal());
        assertEquals(new BigDecimal(big), huge.decimal());

        assertEquals(parser.parse("1"), parser.parse("1.0"));
        assertEquals(parser.parse("100"), parser.parse("1e2"));
        assertEquals(parser.parse("0"), parser.parse("-0"));
        assertEquals(parser.parse("0"), parser.parse("0.00"));
        assertEquals(parser.parse("100"), parser.parse("1E+2"));
        assertEquals(parser.parse("1").hashCode(), parser.parse("1.0").hashCode());
        assertEquals(parser.parse("100").hashCode(), parser.parse("1e2").hashCode());
        assertEquals(parser.parse("0").hashCode(), parser.parse("-0").hashCode());
        assertEquals(parser.parse("{\"b\":1,\"a\":2}"), parser.parse("{\"a\":2,\"b\":1.0}"));
    }

    @Test
    void stringsDecodeEscapesSurrogatePairsAndLoneSurrogates() {
        assertEquals("\"\\/\b\f\n\r\tA", text("\"\\\"\\\\\\/\\b\\f\\n\\r\\t\\u0041\""));
        assertEquals("A", text("\"\\u0041\""));
        assertEquals("é", text("\"\\u00e9\""));
        assertEquals("/", text("\"\\/\""));
        assertEquals("\u2028", text("\"\u2028\""));

        String emoji = text("\"\\uD83D\\uDE00\"");
        assertEquals(0x1F600, emoji.codePointAt(0));
        assertEquals(2, emoji.length());
        assertEquals("\uD83D\uDE00!", text("\"\\uD83D\\uDE00!\""));

        String lone = text("\"\\uD800\"");
        assertEquals(1, lone.length());
        assertEquals('\uD800', lone.charAt(0));
        assertEquals("\uD800A", text("\"\\uD800\\u0041\""));
        assertEquals("\uDC00\uD800", text("\"\\uDC00\\uD800\""));
        assertEquals("\u0000", text("\"\\u0000\""));
        assertEquals("a\nb", text("\"a\\nb\""));
    }

    @Test
    void rejectsSyntaxWithLineAndColumn() {
        assertFails("", 1, 1, "expected value");
        assertFails("   ", 1, 4, "expected value");
        assertFails("+1", 1, 1, "unexpected character '+'");
        assertFails(".1", 1, 1, "unexpected character '.'");
        assertFails("01", 1, 1, "leading zero");
        assertFails("-01", 1, 1, "leading zero");
        assertFails("00.1", 1, 1, "leading zero");
        assertFails("-", 1, 1, "invalid number");
        assertFails("1.", 1, 3, "invalid number");
        assertFails("1e", 1, 3, "invalid number");
        assertFails("1e+", 1, 4, "invalid number");
        assertFails("1e-", 1, 4, "invalid number");
        assertFails("-.1", 1, 1, "invalid number");
        assertFails("truee", 1, 1, "invalid literal");
        assertFails("tru", 1, 1, "invalid literal");
        assertFails("True", 1, 1, "unexpected character 'T'");
        assertFails("[1,]", 1, 4, "trailing comma");
        assertFails("{\"a\":1,}", 1, 8, "trailing comma");
        assertFails("[1 2]", 1, 4, "expected ',' or ']'");
        assertFails("{\"a\" 1}", 1, 6, "expected ':'");
        assertFails("{", 1, 2, "expected object key");
        assertFails("[", 1, 2, "expected value");
        assertFails("1 2", 1, 3, "unexpected trailing content");
        assertFails("0x1", 1, 2, "unexpected character 'x'");
        assertFails("[1, // no]", 1, 5, "unexpected character '/'");
        assertFails("\"abc", 1, 1, "unterminated string");
        assertFails("\"\\q\"", 1, 2, "invalid escape");
        assertFails("\"\\'\"", 1, 2, "invalid escape");
        assertFails("\"\\u12", 1, 2, "short unicode escape");
        assertFails("\"\\u", 1, 2, "short unicode escape");
        assertFails("\"\\u12\"", 1, 2, "bad unicode escape");
        assertFails("\"\\u12GG\"", 1, 2, "bad unicode escape");
        assertFails("\"\\u\"", 1, 2, "bad unicode escape");
        assertFails("\"a\u0001b\"", 1, 3, "unescaped control character");
        assertFails("[\u000c1]", 1, 2, "unexpected character '\\u000c'");
        assertFails("{\"a\":1,\"a\":2}", 1, 8, "duplicate object key \"a\"");
        assertFails("{\"a\":1,\"\\u0061\":2}", 1, 8, "duplicate object key \"a\"");
        assertFails("{\"a\"\r\n1}", 2, 1, "expected ':'");
    }

    @Test
    void validNumbersAndWhitespace() {
        for (String literal : List.of("0", "-0", "0.0", "0e1", "0E-1", "-12", "3.14", "1e10", "1E-2", "1.5e+2")) {
            JsonNumber number = (JsonNumber) parser.parse(literal);
            assertEquals(literal, number.literal());
            assertEquals(literal, JsonWriter.compact(number));
        }
        assertEquals(parser.parse("[1,2]"), parser.parse("\n\t[ 1 ,\r\n 2 ]\r\n"));
    }

    @Test
    void nestingDepthCountsContainersOnly() {
        JsonParser limited = new JsonParser(2);
        assertEquals(parser.parse("[[1]]"), limited.parse("[[1]]"));
        assertEquals(parser.parse("{\"a\":{\"b\":1}}"), limited.parse("{\"a\":{\"b\":1}}"));
        assertFails(limited, "[[[1]]]", 1, 3, "maximum nesting depth 2 exceeded");
        assertFails(new JsonParser(1), "{\"a\":{\"b\":1}}", 1, 6, "maximum nesting depth 1 exceeded");
        assertFails(limited, "[\n[\n[\n1\n]\n]\n]", 3, 1, "maximum nesting depth 2 exceeded");
        assertThrows(IllegalArgumentException.class, () -> new JsonParser(0));
    }

    @Test
    void roundTripPreservesStructureAndCanonicalTextIsStable() {
        String json = "{\"b\":1,\"a\":[2,{\"c\":\"x\\ny\",\"d\":null},true],\"n\":-12.50}";
        JsonValue once = parser.parse(json);
        String written = JsonWriter.compact(once);
        assertEquals(json, written);
        assertEquals(written, JsonWriter.compact(parser.parse(written)));
        assertEquals(once, parser.parse(written));
    }

    private static String text(String json) {
        JsonValue value = new JsonParser().parse(json);
        if (value instanceof JsonString string) {
            return string.value();
        }
        throw new AssertionError(value);
    }

    private void assertFails(String json, int line, int column, String detail) {
        assertFails(parser, json, line, column, detail);
    }

    private static void assertFails(JsonParser parser, String json, int line, int column, String detail) {
        JsonException failure = assertThrows(JsonException.class, () -> parser.parse(json));
        assertEquals(line, failure.line());
        assertEquals(column, failure.column());
        assertEquals(line + ":" + column + ": " + detail, failure.getMessage());
    }
}
