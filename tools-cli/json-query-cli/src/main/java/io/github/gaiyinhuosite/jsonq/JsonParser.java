package io.github.gaiyinhuosite.jsonq;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Recursive-descent parser for one RFC 8259 value. Nesting counts each {@code {} } or {@code []}
 * as one level, starting at 1 for the root. Scalars do not add a level of their own. Duplicate
 * object keys are an error. The message of a {@link JsonException} is {@code line:column: detail}.
 */
public final class JsonParser {

    public static final int DEFAULT_MAX_DEPTH = 512;

    private final int maxDepth;

    public JsonParser() {
        this(DEFAULT_MAX_DEPTH);
    }

    public JsonParser(int maxDepth) {
        if (maxDepth < 1) {
            throw new IllegalArgumentException("maxDepth must be positive");
        }
        this.maxDepth = maxDepth;
    }

    public JsonValue parse(String text) {
        if (text == null) {
            throw new IllegalArgumentException("text");
        }
        return new Parser(text, maxDepth).parse();
    }

    private static final class Parser {
        private final JsonLexer lexer;
        private final int maxDepth;
        private JsonToken token;

        private Parser(String text, int maxDepth) {
            this.lexer = new JsonLexer(text);
            this.maxDepth = maxDepth;
        }

        private JsonValue parse() {
            advance();
            JsonValue value = parseValue(1);
            if (token.kind() != JsonToken.Kind.EOF) {
                throw error("unexpected trailing content");
            }
            return value;
        }

        private JsonValue parseValue(int depth) {
            return switch (token.kind()) {
                case LBRACE -> parseObject(depth);
                case LBRACKET -> parseArray(depth);
                case STRING -> {
                    JsonString value = new JsonString(token.text());
                    advance();
                    yield value;
                }
                case NUMBER -> {
                    JsonNumber value = JsonNumber.of(token.text());
                    advance();
                    yield value;
                }
                case TRUE -> {
                    advance();
                    yield JsonBoolean.TRUE;
                }
                case FALSE -> {
                    advance();
                    yield JsonBoolean.FALSE;
                }
                case NULL -> {
                    advance();
                    yield JsonNull.INSTANCE;
                }
                default -> throw error("expected value");
            };
        }

        private JsonObject parseObject(int depth) {
            if (depth > maxDepth) {
                throw error("maximum nesting depth " + maxDepth + " exceeded");
            }
            advance();
            Map<String, JsonValue> members = new LinkedHashMap<>();
            if (token.kind() == JsonToken.Kind.RBRACE) {
                advance();
                return new JsonObject(members);
            }
            while (true) {
                if (token.kind() != JsonToken.Kind.STRING) {
                    throw error("expected object key");
                }
                String key = token.text();
                JsonToken keyToken = token;
                advance();
                if (token.kind() != JsonToken.Kind.COLON) {
                    throw error("expected ':'");
                }
                advance();
                JsonValue child = parseValue(depth + 1);
                if (members.containsKey(key)) {
                    throw new JsonException(
                            keyToken.line(),
                            keyToken.column(),
                            "duplicate object key " + JsonWriter.compact(new JsonString(key)));
                }
                members.put(key, child);
                if (token.kind() == JsonToken.Kind.COMMA) {
                    advance();
                    if (token.kind() == JsonToken.Kind.RBRACE || token.kind() == JsonToken.Kind.EOF) {
                        throw error("trailing comma");
                    }
                    continue;
                }
                if (token.kind() == JsonToken.Kind.RBRACE) {
                    advance();
                    return new JsonObject(members);
                }
                throw error("expected ',' or '}'");
            }
        }

        private JsonArray parseArray(int depth) {
            if (depth > maxDepth) {
                throw error("maximum nesting depth " + maxDepth + " exceeded");
            }
            advance();
            List<JsonValue> elements = new ArrayList<>();
            if (token.kind() == JsonToken.Kind.RBRACKET) {
                advance();
                return new JsonArray(elements);
            }
            while (true) {
                elements.add(parseValue(depth + 1));
                if (token.kind() == JsonToken.Kind.COMMA) {
                    advance();
                    if (token.kind() == JsonToken.Kind.RBRACKET || token.kind() == JsonToken.Kind.EOF) {
                        throw error("trailing comma");
                    }
                    continue;
                }
                if (token.kind() == JsonToken.Kind.RBRACKET) {
                    advance();
                    return new JsonArray(elements);
                }
                throw error("expected ',' or ']'");
            }
        }

        private void advance() {
            token = lexer.next();
        }

        private JsonException error(String detail) {
            return new JsonException(token.line(), token.column(), detail);
        }
    }
}
