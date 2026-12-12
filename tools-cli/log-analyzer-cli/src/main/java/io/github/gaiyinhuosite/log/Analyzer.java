package io.github.gaiyinhuosite.log;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Folds a stream of lines into a {@link Report}. Each line is parsed and discarded. Retained state
 * is the counters, the status map, and one fixed histogram per distinct normalized endpoint.
 */
public final class Analyzer {

    private final RecordFilter filter;
    private long requests;
    private long filtered;
    private long badLines;
    private long errors;
    private Instant from;
    private Instant to;
    private final LatencyHistogram latency = new LatencyHistogram();
    private final Map<Integer, Long> status = new TreeMap<>();
    private final Map<EndpointKey, EndpointStats> endpoints = new LinkedHashMap<>();

    public Analyzer(RecordFilter filter) {
        this.filter = filter == null ? RecordFilter.all() : filter;
    }

    public void accept(String line) {
        LogLineParser.ParseResult result = LogLineParser.parse(line);
        if (result instanceof LogLineParser.ParseResult.Invalid) {
            badLines++;
            return;
        }
        if (result instanceof LogLineParser.ParseResult.Ok ok) {
            absorb(ok.record());
        }
    }

    public Report report(int top) {
        if (top < 1) {
            throw new IllegalArgumentException("top must be positive");
        }
        List<EndpointStats> byCount = new ArrayList<>(endpoints.values());
        byCount.sort(Analyzer::compareCount);
        List<EndpointStats> byAverage = new ArrayList<>(endpoints.values());
        byAverage.sort(Analyzer::compareAverage);
        if (byAverage.size() > top) {
            byAverage = byAverage.subList(0, top);
        }
        return new Report(
                requests,
                filtered,
                badLines,
                errors,
                from,
                to,
                latency.p50(),
                latency.p95(),
                latency.p99(),
                status,
                toEndpoints(byCount),
                toEndpoints(byAverage));
    }

    private void absorb(LogRecord record) {
        if (!filter.keep(record)) {
            filtered++;
            return;
        }
        requests++;
        if (record.status() >= 500) {
            errors++;
        }
        if (from == null || record.time().isBefore(from)) {
            from = record.time();
        }
        if (to == null || record.time().isAfter(to)) {
            to = record.time();
        }
        latency.add(record.latencyMs());
        status.merge(record.status(), 1L, Long::sum);
        String normalized = PathNormalizer.normalize(record.path());
        EndpointKey key = new EndpointKey(record.method(), normalized);
        endpoints.computeIfAbsent(key, ignored -> new EndpointStats(record.method(), normalized))
                .add(record.latencyMs());
    }

    private List<Report.Endpoint> toEndpoints(List<EndpointStats> stats) {
        List<Report.Endpoint> out = new ArrayList<>(stats.size());
        for (EndpointStats stat : stats) {
            out.add(new Report.Endpoint(
                    stat.method,
                    stat.path,
                    stat.count,
                    (double) stat.totalLatencyMs / stat.count,
                    Report.rate(stat.count, from, to),
                    unbox(stat.histogram.p50()),
                    unbox(stat.histogram.p95()),
                    unbox(stat.histogram.p99())));
        }
        return out;
    }

    private static long unbox(Long percentile) {
        if (percentile == null) {
            throw new IllegalStateException("endpoint histogram is empty");
        }
        return percentile;
    }

    private static int compareCount(EndpointStats left, EndpointStats right) {
        int cmp = Long.compare(right.count, left.count);
        if (cmp != 0) {
            return cmp;
        }
        return compareName(left, right);
    }

    private static int compareAverage(EndpointStats left, EndpointStats right) {
        int cmp = Double.compare(
                (double) right.totalLatencyMs / right.count,
                (double) left.totalLatencyMs / left.count);
        if (cmp != 0) {
            return cmp;
        }
        cmp = Long.compare(right.count, left.count);
        if (cmp != 0) {
            return cmp;
        }
        return compareName(left, right);
    }

    private static int compareName(EndpointStats left, EndpointStats right) {
        int cmp = left.method.compareTo(right.method);
        if (cmp != 0) {
            return cmp;
        }
        return left.path.compareTo(right.path);
    }

    private record EndpointKey(String method, String path) {}

    private static final class EndpointStats {
        private final String method;
        private final String path;
        private long count;
        private long totalLatencyMs;
        private final LatencyHistogram histogram = new LatencyHistogram();

        private EndpointStats(String method, String path) {
            this.method = method;
            this.path = path;
        }

        private void add(long latencyMs) {
            count++;
            totalLatencyMs += latencyMs;
            histogram.add(latencyMs);
        }
    }
}
