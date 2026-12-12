package io.github.gaiyinhuosite.log;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Keeps a record only when every active constraint matches. Prefixes are OR. The regex is a
 * substring match ({@link java.util.regex.Matcher#find()}), applied to the path after the query
 * string is removed. {@code since} is inclusive and {@code until} is exclusive.
 */
public final class RecordFilter {

    private final Instant since;
    private final Instant until;
    private final StatusFilter status;
    private final List<String> prefixes;
    private final Pattern pathRegex;
    private final Long minLatencyMs;

    private RecordFilter(
            Instant since,
            Instant until,
            StatusFilter status,
            List<String> prefixes,
            Pattern pathRegex,
            Long minLatencyMs) {
        this.since = since;
        this.until = until;
        this.status = Objects.requireNonNull(status, "status");
        this.prefixes = List.copyOf(prefixes);
        this.pathRegex = pathRegex;
        this.minLatencyMs = minLatencyMs;
    }

    public static RecordFilter all() {
        return new RecordFilter(null, null, StatusFilter.all(), List.of(), null, null);
    }

    public static RecordFilter of(
            Instant since,
            Instant until,
            StatusFilter status,
            List<String> prefixes,
            Pattern pathRegex,
            Long minLatencyMs) {
        List<String> copy = new ArrayList<>();
        if (prefixes != null) {
            for (String prefix : prefixes) {
                Objects.requireNonNull(prefix, "prefix");
                copy.add(prefix);
            }
        }
        return new RecordFilter(
                since,
                until,
                status == null ? StatusFilter.all() : status,
                copy,
                pathRegex,
                minLatencyMs);
    }

    public boolean keep(LogRecord record) {
        Objects.requireNonNull(record, "record");
        Instant time = record.time();
        if (since != null && time.isBefore(since)) {
            return false;
        }
        if (until != null && !time.isBefore(until)) {
            return false;
        }
        if (!status.matches(record.status())) {
            return false;
        }
        if (minLatencyMs != null && record.latencyMs() < minLatencyMs) {
            return false;
        }
        String path = record.path();
        if (!prefixes.isEmpty()) {
            boolean matched = false;
            for (String prefix : prefixes) {
                if (path.startsWith(prefix)) {
                    matched = true;
                    break;
                }
            }
            if (!matched) {
                return false;
            }
        }
        return pathRegex == null || pathRegex.matcher(path).find();
    }
}
