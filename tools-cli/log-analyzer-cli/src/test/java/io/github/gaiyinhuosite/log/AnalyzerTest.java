package io.github.gaiyinhuosite.log;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class AnalyzerTest {

    private static final String T0 = "2026-12-12T00:00:00Z";

    @Test
    void combinesTimeStatusPrefixRegexAndMinLatency() {
        RecordFilter filter = RecordFilter.of(
                Instant.parse("2026-12-12T00:00:10Z"),
                Instant.parse("2026-12-12T00:00:50Z"),
                StatusFilter.parse(List.of("5xx")),
                List.of("/api/users"),
                Pattern.compile("users/[0-9]+"),
                100L);
        Report report = analyze(
                filter,
                line("2026-12-12T00:00:00Z", "GET", "/api/users/1", 500, 150),
                line("2026-12-12T00:00:10Z", "GET", "/api/users/2", 500, 50),
                line("2026-12-12T00:00:20Z", "GET", "/api/users/3", 502, 150),
                line("2026-12-12T00:00:30Z", "POST", "/api/orders", 500, 400),
                line("2026-12-12T00:00:40Z", "GET", "/api/users/9", 500, 180),
                line("2026-12-12T00:01:00Z", "GET", "/api/users/4", 500, 200),
                line("2026-12-12T00:00:25Z", "GET", "/api/users/x", 404, 300),
                "not a log");
        assertEquals(2, report.requests());
        assertEquals(5, report.filtered());
        assertEquals(1, report.badLines());
        assertEquals(2, report.errors());
        assertEquals(1.0, report.errorRate(), 0.0);
        assertEquals(150L, report.p50().longValue());
        assertEquals(180L, report.p95().longValue());
        assertEquals(180L, report.p99().longValue());
        assertEquals(1, report.endpoints().size());
        assertEquals("/api/users/{id}", report.endpoints().get(0).path());
        assertEquals(2, report.endpoints().get(0).count());
        assertEquals(165.0, report.endpoints().get(0).avgMs(), 0.0);
    }

    @Test
    void ranksSlowestByAverageThenCount() {
        List<Report.Endpoint> slowest = analyzeTop(2);
        assertEquals(2, slowest.size());
        assertEquals("POST", slowest.get(0).method());
        assertEquals("/c", slowest.get(0).path());
        assertEquals(3, slowest.get(0).count());
        assertEquals(50.0, slowest.get(0).avgMs(), 0.0);
        assertEquals(50L, slowest.get(0).p50());
        assertEquals(50L, slowest.get(0).p99());
        assertEquals("GET", slowest.get(1).method());
        assertEquals("/b", slowest.get(1).path());
        assertEquals(1, slowest.get(1).count());

        Report sameInstant = analyze(
                RecordFilter.all(),
                line(T0, "GET", "/b", 200, 50),
                line(T0, "POST", "/c", 200, 50));
        assertNull(sameInstant.qps());
    }

    @Test
    void mergesIdsAndDropsTheQueryString() {
        Report merged = analyze(
                RecordFilter.all(),
                line(T0, "GET", "/api/users/1?x=1", 200, 8),
                line(T0, "GET", "/api/users/2", 200, 12));
        assertEquals(1, merged.endpoints().size());
        assertEquals("GET", merged.endpoints().get(0).method());
        assertEquals("/api/users/{id}", merged.endpoints().get(0).path());
        assertEquals(2, merged.endpoints().get(0).count());
        assertEquals(10.0, merged.endpoints().get(0).avgMs(), 0.0);
    }

    @Test
    void percentilesFollowNearestRankAndQpsUsesEarliestToLatest() {
        Report report = analyze(
                RecordFilter.all(),
                line("2026-12-12T00:00:30Z", "GET", "/health", 200, 30),
                line("2026-12-12T00:00:00Z", "GET", "/health", 200, 10),
                line("2026-12-12T00:00:10Z", "GET", "/health", 500, 20),
                line("2026-12-12T00:00:20Z", "GET", "/health", 200, 40));
        assertEquals(Instant.parse("2026-12-12T00:00:00Z"), report.from());
        assertEquals(Instant.parse("2026-12-12T00:00:30Z"), report.to());
        assertEquals(4 / 30.0, report.qps(), 1e-12);
        assertEquals(20L, report.p50().longValue());
        assertEquals(40L, report.p95().longValue());
        assertEquals(40L, report.p99().longValue());
        assertEquals(1, report.errors());
        assertEquals(0.25, report.errorRate(), 0.0);
        assertEquals(1L, report.status().get(500));
        assertEquals(3L, report.status().get(200));
    }

    @Test
    void countsALargeStreamWithoutKeepingLinesAndCollapsesIds() {
        Analyzer analyzer = new Analyzer(RecordFilter.all());
        for (int i = 0; i < 2_000; i++) {
            analyzer.accept(line(T0, "GET", "/api/items/" + (i % 7), i % 11 == 0 ? 500 : 200, 10 + (i % 5)));
        }
        analyzer.accept("broken");
        Report report = analyzer.report(5);
        assertEquals(2_000, report.requests());
        assertEquals(1, report.badLines());
        assertEquals(1, report.endpoints().size());
        assertEquals("/api/items/{id}", report.endpoints().get(0).path());
        assertEquals(12.0, report.endpoints().get(0).avgMs(), 1e-9);
        assertEquals(12L, report.p50().longValue());
        assertEquals(14L, report.p95().longValue());
        assertEquals(14L, report.p99().longValue());
    }

    @Test
    void minLatencyIsInclusiveAndUntilIsExclusive() {
        RecordFilter filter = RecordFilter.of(
                Instant.parse("2026-12-12T00:00:00Z"),
                Instant.parse("2026-12-12T00:00:02Z"),
                StatusFilter.all(),
                List.of("/api", "/health"),
                null,
                100L);
        Report report = analyze(
                filter,
                line("2026-12-12T00:00:00Z", "GET", "/api/a", 200, 100),
                line("2026-12-12T00:00:01Z", "GET", "/health", 200, 99),
                line("2026-12-12T00:00:02Z", "GET", "/api/a", 200, 100),
                line("2026-12-12T00:00:01Z", "GET", "/other", 200, 100));
        assertEquals(1, report.requests());
        assertEquals(3, report.filtered());
        assertEquals("/api/a", report.endpoints().get(0).path());
    }

    @Test
    void rejectsANonPositiveTop() {
        Analyzer analyzer = new Analyzer(RecordFilter.all());
        assertThrows(IllegalArgumentException.class, () -> analyzer.report(0));
    }

    private static List<Report.Endpoint> analyzeTop(int top) {
        Analyzer analyzer = new Analyzer(RecordFilter.all());
        analyzer.accept(line(T0, "GET", "/a", 200, 10));
        analyzer.accept(line(T0, "GET", "/a", 200, 10));
        analyzer.accept(line(T0, "GET", "/a", 200, 10));
        analyzer.accept(line(T0, "GET", "/a", 200, 10));
        analyzer.accept(line(T0, "GET", "/a", 200, 10));
        analyzer.accept(line(T0, "GET", "/b", 200, 50));
        analyzer.accept(line(T0, "POST", "/c", 200, 50));
        analyzer.accept(line(T0, "POST", "/c", 200, 50));
        analyzer.accept(line(T0, "POST", "/c", 200, 50));
        analyzer.accept(line(T0, "GET", "/d", 200, 40));
        analyzer.accept(line(T0, "GET", "/d", 200, 40));
        return analyzer.report(top).slowest();
    }

    private static Report analyze(RecordFilter filter, String... lines) {
        Analyzer analyzer = new Analyzer(filter);
        for (String line : lines) {
            analyzer.accept(line);
        }
        return analyzer.report(5);
    }

    private static String line(String time, String method, String path, int status, long latency) {
        return time + " INFO " + method + " " + path + " " + status + " " + latency;
    }
}
