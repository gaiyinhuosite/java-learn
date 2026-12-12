package io.github.gaiyinhuosite.log;

import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Aggregated view of the records that passed the filter.
 *
 * <p>{@code requests} is that set. {@code filtered} counts lines that parsed but were excluded.
 * {@code badLines} counts non-blank lines that did not parse. {@code errors} counts kept records
 * whose status is 500 or higher. QPS uses the span from the earliest kept timestamp to the latest,
 * not file order, and is null when that span is zero.
 */
public record Report(
        long requests,
        long filtered,
        long badLines,
        long errors,
        Instant from,
        Instant to,
        Long p50,
        Long p95,
        Long p99,
        Map<Integer, Long> status,
        List<Endpoint> endpoints,
        List<Endpoint> slowest) {

    public Report {
        status = Collections.unmodifiableMap(new TreeMap<>(status));
        endpoints = List.copyOf(endpoints);
        slowest = List.copyOf(slowest);
    }

    /** {@code errors / requests}, or 0 when nothing was kept. */
    public double errorRate() {
        if (requests == 0) {
            return 0d;
        }
        return (double) errors / requests;
    }

    /** Requests divided by the observed span, or null when the span is empty or zero. */
    public Double qps() {
        return rate(requests, from, to);
    }

    static Double rate(long count, Instant start, Instant end) {
        if (start == null || end == null || count == 0) {
            return null;
        }
        long nanos = Duration.between(start, end).toNanos();
        if (nanos <= 0) {
            return null;
        }
        return count * 1_000_000_000d / nanos;
    }

    /**
     * One normalized endpoint. {@code qps} uses the report's global span, so two endpoints are
     * compared over the same window. Percentiles come from that endpoint's own histogram.
     */
    public record Endpoint(
            String method,
            String path,
            long count,
            double avgMs,
            Double qps,
            long p50,
            long p95,
            long p99) {}
}
