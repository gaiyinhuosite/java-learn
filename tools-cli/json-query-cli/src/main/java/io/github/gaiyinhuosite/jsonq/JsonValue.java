package io.github.gaiyinhuosite.jsonq;

/**
 * One JSON value. Objects keep the key order of the document. Numbers keep the literal they were
 * parsed from; {@link JsonNumber#equals} compares the numeric value.
 */
public sealed interface JsonValue
        permits JsonNull, JsonBoolean, JsonNumber, JsonString, JsonArray, JsonObject {
}
