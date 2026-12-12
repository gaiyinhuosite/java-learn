package io.github.gaiyinhuosite.log;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ReportTest {

    @Test
    void textTableAlignsColumnsAndJsonRoundTripsAQuotedPath() {
        Analyzer analyzer = new Analyzer(RecordFilter.all());
        analyzer.accept("{\"timestamp\":\"2026-12-12T00:00:00Z\",\"method\":\"GET\",\"path\":\"/api/a\\\"b\","
                + "\"status\":200,\"latency_ms\":4}");
        analyzer.accept("2026-12-12T00:00:10Z INFO POST /api/orders/9 500 20");
        Report report = analyzer.report(5);
        String text = TextReport.format(report);
        List<String> rows = table(text, "endpoints");
        assertEquals(
                List.of("method", "path", "count", "avg_ms", "qps", "p50", "p95", "p99"),
                columns(rows.get(0)));
        assertEquals(List.of("GET", "/api/a\"b", "1", "4.000", "0.100000", "4", "4", "4"), columns(rows.get(1)));
        assertEquals(List.of("POST", "/api/orders/{id}", "1", "20.000", "0.100000", "20", "20", "20"), columns(rows.get(2)));
        assertTrue(text.contains("errors      1\n"));
        assertTrue(text.contains("error_rate  50.00%\n"));
        assertTrue(text.contains("qps         0.200000\n"));

        Map<?, ?> root = object(Json.parse(JsonReport.format(report)));
        assertEquals(2L, root.get("requests"));
        assertEquals(1L, root.get("errors"));
        assertEquals(0.5d, ((Number) root.get("errorRate")).doubleValue(), 1e-9);
        List<?> endpoints = array(root.get("endpoints"));
        Map<?, ?> first = object(endpoints.get(0));
        assertEquals("/api/a\"b", first.get("path"));
        assertEquals("GET", first.get("method"));
        Map<?, ?> slowestFirst = object(array(root.get("slowest")).get(0));
        assertEquals("POST", slowestFirst.get("method"));
        assertEquals("/api/orders/{id}", slowestFirst.get("path"));
    }

    @Test
    void emptyReportUsesDashesAndNulls() {
        Report report = new Analyzer(RecordFilter.all()).report(5);
        String text = TextReport.format(report);
        assertTrue(text.contains("requests    0\n"));
        assertTrue(text.contains("bad_lines   0\n"));
        assertTrue(text.contains("error_rate  0.00%\n"));
        assertTrue(text.contains("from        -\n"));
        assertTrue(text.contains("qps         -\n"));
        assertTrue(text.contains("p50         -\n"));
        assertTrue(text.contains("p99         -\n"));
        assertTrue(text.contains("method  path  count  avg_ms  qps  p50  p95  p99\n"));

        Map<?, ?> root = object(Json.parse(JsonReport.format(report)));
        assertEquals(0L, root.get("requests"));
        assertEquals(0L, root.get("badLines"));
        assertNull(root.get("qps"));
        assertNull(root.get("from"));
        Map<?, ?> latency = object(root.get("latencyMs"));
        assertNull(latency.get("p50"));
        assertNull(latency.get("p99"));
        assertEquals(0, object(root.get("status")).size());
        assertEquals(0, array(root.get("endpoints")).size());
        assertEquals(0, array(root.get("slowest")).size());
        assertEquals(0.0, report.errorRate(), 0.0);
        assertNull(report.qps());
    }

    private static List<String> table(String text, String title) {
        int start = text.indexOf(title + "\n");
        assertTrue(start >= 0, title);
        start += title.length() + 1;
        int end = text.indexOf("\n\n", start);
        String block = end < 0 ? text.substring(start) : text.substring(start, end);
        return block.lines().toList();
    }

    private static List<String> columns(String line) {
        return Arrays.asList(line.trim().split("\\s{2,}"));
    }

    private static Map<?, ?> object(Object value) {
        if (value instanceof Map<?, ?> map) {
            return map;
        }
        throw new AssertionError("not an object: " + value);
    }

    private static List<?> array(Object value) {
        if (value instanceof List<?> list) {
            return list;
        }
        throw new AssertionError("not an array: " + value);
    }
}
