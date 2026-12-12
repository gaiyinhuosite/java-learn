package io.github.gaiyinhuosite.log;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/** Validated command-line options. {@code since} is inclusive, {@code until} is exclusive. */
public record Options(
        Instant since,
        Instant until,
        StatusFilter status,
        List<String> pathPrefixes,
        Pattern pathRegex,
        Long minLatencyMs,
        int top,
        Format format,
        List<String> files) {

    public enum Format {
        TEXT,
        JSON;

        static Format parse(String value) {
            if (value == null) {
                throw new IllegalArgumentException("bad --format: null");
            }
            return switch (value.toLowerCase(Locale.ROOT)) {
                case "text" -> TEXT;
                case "json" -> JSON;
                default -> throw new IllegalArgumentException("bad --format: " + value);
            };
        }
    }

    public Options {
        Objects.requireNonNull(status, "status");
        pathPrefixes = List.copyOf(pathPrefixes);
        Objects.requireNonNull(format, "format");
        files = List.copyOf(files);
        if (top < 1) {
            throw new IllegalArgumentException("top must be positive");
        }
    }

    public RecordFilter filter() {
        return RecordFilter.of(since, until, status, pathPrefixes, pathRegex, minLatencyMs);
    }
}
