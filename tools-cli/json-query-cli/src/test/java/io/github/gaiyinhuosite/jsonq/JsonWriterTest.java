package io.github.gaiyinhuosite.jsonq;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import org.junit.jupiter.api.Test;

class JsonWriterTest {

    private final JsonParser parser = new JsonParser();

    @Test
    void prettyPrintsWithIndentAndSortsKeysRecursively() {
        JsonValue value = parser.parse("{\"b\":1,\"a\":[2,{\"d\":4,\"c\":3}],\"z\":{},\"y\":[]}");
        assertEquals("""
                {
                  "a": [
                    2,
                    {
                      "c": 3,
                      "d": 4
                    }
                  ],
                  "b": 1,
                  "y": [],
                  "z": {}
                }
                """.stripIndent().strip(), new JsonWriter(true, 2, true).write(value));
    }

    @Test
    void prettyIndentIsConfigurableAndEmptyContainersStayInline() {
        JsonValue value = parser.parse("{\"b\":[1],\"a\":{}}");
        assertEquals("{\n\"a\": {},\n\"b\": [\n1\n]\n}", new JsonWriter(true, 0, true).write(value));
        assertEquals("""
                {
                    "a": {},
                    "b": [
                        1
                    ]
                }
                """.stripIndent().strip(), new JsonWriter(true, 4, true).write(value));
        assertEquals("[2,1]", new JsonWriter(false, 2, true).write(parser.parse("[2,1]")));
        assertEquals("{\"A\":3,\"b\":2,\"é\":1}", new JsonWriter(false, 2, true).write(parser.parse("{\"é\":1,\"b\":2,\"A\":3}")));
    }

    @Test
    void stringsRoundTripThroughTheWriter() {
        String json = "\"\\\"\\\\\\b\\f\\n\\r\\t\\u0001\\uD83D\\uDE00\"";
        JsonValue once = parser.parse(json);
        String written = JsonWriter.compact(once);
        JsonValue twice = parser.parse(written);
        assertEquals(once, twice);
        assertEquals(written, JsonWriter.compact(twice));
        assertFalse(written.contains("\\uD83D"));
        assertEquals("\"\\ud800\"", JsonWriter.compact(parser.parse("\"\\uD800\"")));
        assertEquals("\"\\u0000\"", JsonWriter.compact(parser.parse("\"\\u0000\"")));
    }

    @Test
    void compactOutputHasNoInsignificantWhitespace() {
        String compact = JsonWriter.compact(parser.parse(" { \"a\" : [ 1 , 2 ] } "));
        assertEquals("{\"a\":[1,2]}", compact);
        assertEquals(compact, new JsonWriter(false, 4, false).write(parser.parse(compact)));
    }
}
