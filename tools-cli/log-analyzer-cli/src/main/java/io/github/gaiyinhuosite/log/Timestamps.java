package io.github.gaiyinhuosite.log;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

/** ISO-8601 instants, and epoch numbers that show up in JSON logs. */
final class Timestamps {

    private Timestamps() {}

    /**
     * Parses an ISO-8601 instant ({@code 2026-12-12T00:00:00Z}), an offset date-time, or a zoned
     * date-time.
     */
    static Instant parseIso(String text) {
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("bad timestamp");
        }
        String value = text.trim();
        try {
            return Instant.parse(value);
        } catch (DateTimeParseException ignored) {
            // Offset and zoned forms are not instants.
        }
        try {
            return OffsetDateTime.parse(value).toInstant();
        } catch (DateTimeParseException ignored) {
            // Try a zone id next.
        }
        try {
            return ZonedDateTime.parse(value).toInstant();
        } catch (DateTimeParseException failure) {
            throw new IllegalArgumentException("bad timestamp: " + value, failure);
        }
    }

    /**
     * A number {@code >= 100_000_000_000} is epoch milliseconds. A number {@code >= 1_000_000_000}
     * and below that is epoch seconds. Anything smaller is rejected so a latency is not read as a
     * time.
     */
    static Instant parseEpoch(long value) {
        if (value >= 100_000_000_000L) {
            return Instant.ofEpochMilli(value);
        }
        if (value >= 1_000_000_000L) {
            return Instant.ofEpochSecond(value);
        }
        throw new IllegalArgumentException("bad epoch timestamp: " + value);
    }

    static String format(Instant instant) {
        return DateTimeFormatter.ISO_INSTANT.format(instant);
    }
}
