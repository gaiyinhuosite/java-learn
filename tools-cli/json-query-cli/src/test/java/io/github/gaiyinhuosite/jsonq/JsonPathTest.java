package io.github.gaiyinhuosite.jsonq;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class JsonPathTest {

    private final JsonParser parser = new JsonParser();

    @Test
    void selectsRootFieldsIndexesAndWildcards() {
        String json = "{\"a\":{\"b\":1},\"a.b\":2,\"\":3,\"*\":4,\"items\":[{\"name\":\"pen\"},{\"name\":\"book\"}]}";
        assertEquals(List.of(parser.parse(json)), query(json, "$"));
        assertEquals(List.of(parser.parse("1")), query(json, "$.a.b"));
        assertEquals(List.of(), query(json, "$.a.c"));
        assertEquals(List.of(), query(json, "$.a.b.c"));
        assertEquals(List.of(parser.parse("2")), query(json, "$['a.b']"));
        assertEquals(List.of(parser.parse("2")), query(json, "$[\"a.b\"]"));
        assertEquals(List.of(parser.parse("3")), query(json, "$['']"));
        assertEquals(List.of(parser.parse("4")), query(json, "$['*']"));
        assertEquals(List.of(new JsonString("pen"), new JsonString("book")), query(json, "$.items[*].name"));
        assertEquals(
                List.of(parser.parse("{\"b\":1}"), parser.parse("2"), parser.parse("3"), parser.parse("4"),
                        parser.parse("[{\"name\":\"pen\"},{\"name\":\"book\"}]")),
                query(json, "$.*"));
        assertEquals(query(json, "$.*"), query(json, "$[*]"));
        assertEquals(nums(1, 2), query("{\"z\":1,\"y\":2}", "$.*"));
        assertEquals(List.of(parser.parse("3")), query("{\"价格\":3}", "$.价格"));
        assertEquals(List.of(parser.parse("1")), query("{\"a'b\":1}", "$['a\\'b']"));
        assertEquals(List.of(), query("[1,2]", "$.nope"));
        assertEquals(List.of(), query("{\"a\":1}", "$[0]"));
        assertEquals(List.of(), query("[1]", "$.a"));
    }

    @Test
    void indexesFromEitherEndAndSlicesLikePython() {
        String json = "[0,1,2,3,4,5]";
        assertEquals(nums(0), query(json, "$[0]"));
        assertEquals(nums(5), query(json, "$[-1]"));
        assertEquals(nums(4), query(json, "$[-2]"));
        assertEquals(nums(0), query(json, "$[-6]"));
        assertEquals(List.of(), query(json, "$[-7]"));
        assertEquals(List.of(), query(json, "$[6]"));
        assertEquals(nums(1, 2, 3), query(json, "$[1:4]"));
        assertEquals(nums(0, 2, 4), query(json, "$[::2]"));
        assertEquals(nums(5, 4, 3, 2, 1, 0), query(json, "$[::-1]"));
        assertEquals(nums(5, 3, 1), query(json, "$[::-2]"));
        assertEquals(nums(4, 5), query(json, "$[-2:]"));
        assertEquals(nums(0, 1, 2, 3, 4), query(json, "$[:-1]"));
        assertEquals(List.of(), query(json, "$[1:1]"));
        assertEquals(nums(4, 3, 2), query(json, "$[4:1:-1]"));
        assertEquals(nums(5, 3), query(json, "$[5:1:-2]"));
        assertEquals(nums(0, 1, 2, 3, 4, 5), query(json, "$[:]"));
        assertEquals(nums(0, 1, 2, 3, 4, 5), query(json, "$[::]"));
        assertEquals(nums(1, 3), query(json, "$[1:5:2]"));
        assertEquals(List.of(), query(json, "$[10:]"));
        assertEquals(nums(0, 1, 2, 3, 4, 5), query(json, "$[-10:]"));
        assertEquals(nums(0), query(json, "$[::100]"));
        assertEquals(nums(5, 4, 3, 2, 1, 0), query(json, "$[10::-1]"));
        assertEquals(List.of(), query("[]", "$[:]"));
        assertEquals(List.of(), query("[]", "$[::-1]"));
        assertEquals(List.of(), query("[]", "$[-1]"));
        assertEquals(List.of(), query("{\"a\":1}", "$[1:3]"));
        assertEquals(nums(1, 2, 3), query(json, "$[ 1 : 4 : 1 ]"));
        assertEquals(nums(0, 1, 2, 3, 4, 5), query(json, "$[ 0 : 6 ]"));
        assertEquals(nums(1, 2, 3), query(json, "$[ 1 : 4 ]"));
    }

    @Test
    void descendsInDocumentOrder() {
        assertEquals(nums(1, 2), query("{\"book\":{\"id\":1},\"id\":2}", "$..id"));
        assertEquals(List.of(parser.parse("{\"id\":9}"), parser.parse("9")), query("{\"id\":{\"id\":9}}", "$..id"));
        assertEquals(
                List.of(parser.parse("[1]"), parser.parse("1")),
                query("{\"a\":[1]}", "$..*"));
        assertEquals(nums(1, 2, 3), query("{\"a\":{\"id\":1},\"b\":[{\"id\":2},{\"x\":{\"id\":3}}]}", "$..id"));
        assertEquals(nums(2, 4, 5), query("""
                {"items":[{"id":1,"price":5},{"id":2,"price":15}],"extra":{"id":4,"price":11},"bike":{"id":5,"price":19}}
                """, "$..[?(@.price > 10)].id"));
        assertEquals(List.of(parser.parse("[1,2]"), parser.parse("1"), parser.parse("3")),
                query("[[1,2],[3]]", "$..[0]"));
    }

    @Test
    void filtersWithEveryOperatorAndBooleanConnective() {
        String json = """
                [
                  {"n":1,"s":"a","b":true,"z":null,"tags":["red","blue"],"bag":{"x":1,"y":[2]}},
                  {"n":10,"s":"b","b":false,"z":null,"tags":["green"],"bag":{"y":[2],"x":1}},
                  {"n":10.0,"s":"c","b":true,"z":1,"tags":[],"bag":{"x":2,"y":[2]}}
                ]
                """;
        assertEquals(List.of(1, 2), indexes(json, "$[?(@.n == 10)]"));
        assertEquals(List.of(0), indexes(json, "$[?(@.n != 10)]"));
        assertEquals(List.of(0), indexes(json, "$[?(@.n < 10)]"));
        assertEquals(List.of(0, 1, 2), indexes(json, "$[?(@.n <= 10)]"));
        assertEquals(List.of(1, 2), indexes(json, "$[?(@.n > 1)]"));
        assertEquals(List.of(1, 2), indexes(json, "$[?(@.n >= 10)]"));
        assertEquals(List.of(1), indexes(json, "$[?(@.s == \"b\")]"));
        assertEquals(List.of(1), indexes(json, "$[?(@.s == 'b')]"));
        assertEquals(List.of(1, 2), indexes(json, "$[?(@.s > \"a\")]"));
        assertEquals(List.of(0, 1), indexes(json, "$[?(@.s <= 'b')]"));
        assertEquals(List.of(0, 2), indexes(json, "$[?(@.b == true)]"));
        assertEquals(List.of(1), indexes(json, "$[?(@.b != true)]"));
        assertEquals(List.of(0, 2), indexes(json, "$[?(@.b)]"));
        assertEquals(List.of(0, 1), indexes(json, "$[?(@.z == null)]"));
        assertEquals(List.of(), indexes(json, "$[?(@.missing == null)]"));
        assertEquals(List.of(0, 1, 2), indexes(json, "$[?(@.missing != null)]"));
        assertEquals(List.of(), indexes(json, "$[?(@.n == \"10\")]"));
        assertEquals(List.of(0, 1, 2), indexes(json, "$[?(@.n != \"10\")]"));
        assertEquals(List.of(), indexes(json, "$[?(@.n > \"1\")]"));
        assertEquals(List.of(), indexes(json, "$[?(@.s > 1)]"));
        assertEquals(List.of(2), indexes(json, "$[?(@.n == 10 && @.b == true)]"));
        assertEquals(List.of(0, 2), indexes(json, "$[?(@.n == 1 || @.s == \"c\")]"));
        assertEquals(List.of(0, 2), indexes(json, "$[?(@.n > 5 && @.b == true || @.s == \"a\")]"));
        assertEquals(List.of(2), indexes(json, "$[?((@.n > 5 && @.b == true) && @.s == \"c\")]"));
        assertEquals(List.of(), indexes(json, "$[?(false && false || false)]"));
        assertEquals(List.of(0, 1, 2), indexes(json, "$[?(false && false || true)]"));
        assertEquals(List.of(0, 1, 2), indexes(json, "$[?(true || false && false)]"));
        assertEquals(List.of(), indexes(json, "$[?(false || true && false)]"));
        assertEquals(List.of(0, 1, 2), indexes(json, "$[?(@.bag == @.bag)]"));
        assertEquals(List.of(0, 1), indexes(json, "$[?(@.bag == $[0].bag)]"));
        assertEquals(List.of(0), indexes(json, "$[?(@.bag.y == $[0].bag.y && @.n == 1)]"));
        assertEquals(List.of(1), indexes(json, "$[?(@.bag == $[0].bag && @.n == 10)]"));
        assertEquals(List.of(0, 1, 2), indexes(json, "$[?(0)]"));
        assertEquals(List.of(), indexes(json, "$[?(false)]"));
        assertEquals(List.of(), indexes(json, "$[?(null)]"));
        assertEquals(List.of(0, 1, 2), indexes(json, "$[?(@.tags)]"));
        assertEquals(nums(20), query("[1,20,3]", "$[?(@ > 10)]"));
        assertEquals(nums(1), query("[1,20,3]", "$[?(@ == $[0])]"));
    }

    @Test
    void sampleStoreMatchesTheDocumentedQueries() throws Exception {
        String json = Files.readString(Path.of("samples/store.json"));
        assertEquals(
                List.of("Nigel Rees", "Evelyn Waugh", "Herman Melville", "J. R. R. Tolkien"),
                strings(query(json, "$..author")));
        assertEquals(List.of("Sword of Honour", "The Lord of the Rings"),
                strings(query(json, "$.store.book[?(@.price > 10 && @.active == true)].title")));
        assertEquals(List.of("J. R. R. Tolkien"), strings(query(json, "$.store.book[-1].author")));
        assertEquals(List.of("Evelyn Waugh", "Herman Melville"), strings(query(json, "$.store.book[1:3].author")));
        assertEquals(nums(1, 2, 3, 4, 5), query(json, "$..id"));
        assertEquals(List.of("red"), strings(query(json, "$.store['bicycle'].color")));
        assertEquals(List.of("Moby Dick", "The Lord of the Rings"), strings(query(json, "$.store.book[?(@.isbn)].title")));
        assertEquals(
                List.of("Nigel Rees", "Evelyn Waugh", "Herman Melville"),
                strings(query(json, "$.store.book[?(@.price < $.store.bicycle.price)].author")));
        assertEquals(nums(2, 4, 5), query(json, "$..[?(@.price > 10)].id"));
        assertEquals(4, query(json, "$.store.book[*]").size());
    }

    @Test
    void rejectsBadPathsWithAColumn() {
        assertQueryFails("", 1, 1, "expected '$'");
        assertQueryFails("foo", 1, 1, "expected '$'");
        assertQueryFails("$.", 1, 3, "expected name or '*'");
        assertQueryFails("$..", 1, 4, "expected name, '*', or '['");
        assertQueryFails("$...", 1, 4, "expected name, '*', or '['");
        assertQueryFails("$.1", 1, 3, "expected name or '*'");
        assertQueryFails("$[}", 1, 3, "expected index, slice, name, '*', or filter");
        assertQueryFails("$[::0]", 1, 5, "slice step must not be 0");
        assertQueryFails("$[01]", 1, 3, "leading zero");
        assertQueryFails("$[?]", 1, 4, "expected '('");
        assertQueryFails("$[?(@.a >)]", 1, 10, "expected value");
        assertQueryFails("$[?(@.a & @.b)]", 1, 9, "invalid operator");
        assertQueryFails("$[1:2:3:4]", 1, 8, "expected ']'");
        assertQueryFails("$.a extra", 1, 5, "unexpected trailing content");
        JsonValue root = parser.parse("1");
        assertThrows(IllegalArgumentException.class, () -> JsonPath.query(root, null));
    }

    private List<JsonValue> query(String json, String expression) {
        return JsonPath.query(parser.parse(json), expression);
    }

    private List<JsonValue> nums(int... values) {
        List<JsonValue> out = new ArrayList<>();
        for (int value : values) {
            out.add(parser.parse(Integer.toString(value)));
        }
        return out;
    }

    private static List<String> strings(List<JsonValue> values) {
        List<String> out = new ArrayList<>();
        for (JsonValue value : values) {
            if (value instanceof JsonString string) {
                out.add(string.value());
            } else {
                throw new AssertionError(value);
            }
        }
        return out;
    }

    private List<Integer> indexes(String json, String expression) {
        JsonArray array = (JsonArray) parser.parse(json);
        List<JsonValue> matched = JsonPath.query(array, expression);
        List<Integer> out = new ArrayList<>();
        for (JsonValue value : matched) {
            int index = array.elements().indexOf(value);
            assertTrue(index >= 0, value.toString());
            out.add(index);
        }
        return out;
    }

    private static void assertQueryFails(String expression, int line, int column, String detail) {
        JsonException failure = assertThrows(JsonException.class, () -> JsonPath.query(JsonNumber.of("1"), expression));
        assertEquals(line, failure.line(), failure.getMessage());
        assertEquals(column, failure.column(), failure.getMessage());
        assertEquals(line + ":" + column + ": " + detail, failure.getMessage());
    }
}
