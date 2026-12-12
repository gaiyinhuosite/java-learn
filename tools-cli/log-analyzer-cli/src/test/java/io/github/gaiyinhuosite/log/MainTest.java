package io.github.gaiyinhuosite.log;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class MainTest {

    @Test
    void helpGoesToStdoutAndDoesNotReadFiles() throws Exception {
        Result help = run(new String[] {"--help", "--since", "not-a-date", "missing.log"}, "");
        assertEquals(0, help.code);
        assertTrue(help.out.startsWith("Usage: log-analyzer"));
        assertTrue(help.out.contains("--format"));
        assertTrue(help.out.contains("--status"));
        assertTrue(help.out.contains("Exit codes:"));
        assertEquals("", help.err);

        Result shortHelp = run(new String[] {"-h"}, "");
        assertEquals(0, shortHelp.code);
        assertEquals(help.out, shortHelp.out);
        assertFalse(Files.exists(Path.of("missing.log")));
    }

    @Test
    void badArgumentsExit2AndPrintUsageOnStderr() {
        Result missing = run(new String[] {"--top"}, "");
        assertEquals(2, missing.code);
        assertEquals("", missing.out);
        assertTrue(missing.err.contains("error: missing value for --top"));
        assertTrue(missing.err.contains("Usage:"));

        Result unknown = run(new String[] {"--nope"}, "");
        assertEquals(2, unknown.code);
        assertTrue(unknown.err.contains("error: unknown option: --nope"));

        Result timestamp = run(new String[] {"--since", "yesterday"}, "");
        assertEquals(2, timestamp.code);
        assertTrue(timestamp.err.contains("error: bad timestamp for --since: yesterday"));

        Result order = run(new String[] {"--since", "2026-12-12T00:00:02Z", "--until", "2026-12-12T00:00:02Z"}, "");
        assertEquals(2, order.code);
        assertTrue(order.err.contains("error: --since must be before --until"));

        Result status = run(new String[] {"--status", "6xx"}, "");
        assertEquals(2, status.code);
        assertTrue(status.err.contains("error: bad status spec: 6xx"));

        Result reversed = run(new String[] {"--status", "500-400"}, "");
        assertEquals(2, reversed.code);
        assertTrue(reversed.err.contains("error: bad status spec: 500-400"));

        Result regex = run(new String[] {"--path-regex", "["}, "");
        assertEquals(2, regex.code);
        assertTrue(regex.err.contains("error: bad regex: ["));

        Result latency = run(new String[] {"--min-latency", "-5"}, "");
        assertEquals(2, latency.code);
        assertTrue(latency.err.contains("error: bad --min-latency: -5"));

        Result top = run(new String[] {"--top", "0"}, "");
        assertEquals(2, top.code);
        assertTrue(top.err.contains("error: bad --top: 0"));

        Result format = run(new String[] {"--format", "yaml"}, "");
        assertEquals(2, format.code);
        assertTrue(format.err.contains("error: bad --format: yaml"));

        Result duplicate = run(new String[] {"--top", "1", "--top", "2"}, "");
        assertEquals(2, duplicate.code);
        assertTrue(duplicate.err.contains("error: duplicate option: --top"));

        Result empty = run(new String[] {"--since="}, "");
        assertEquals(2, empty.code);
        assertTrue(empty.err.contains("error: missing value for --since"));
    }

    @Test
    void missingFileExits1WithoutUsage() {
        Result result = run(new String[] {"samples/no-such-access.log"}, "");
        assertEquals(1, result.code);
        assertEquals("", result.out);
        assertTrue(result.err.contains("error: failed to read samples/no-such-access.log"));
        assertTrue(result.err.contains("no such file"));
        assertFalse(result.err.contains("Usage:"));
    }

    @Test
    void endOfOptionsTreatsTheNextTokenAsAFile() {
        Result result = run(new String[] {"--", "--top"}, "");
        assertEquals(1, result.code);
        assertTrue(result.err.contains("failed to read --top"));
    }

    @Test
    void sampleFileMatchesTheKnownTotalsInTextAndJson() throws Exception {
        Result text = run(new String[] {"--top", "5", "samples/access.log"}, "");
        assertEquals(0, text.code);
        assertEquals("", text.err);
        assertTrue(text.out.contains("requests    12\n"));
        assertTrue(text.out.contains("filtered    0\n"));
        assertTrue(text.out.contains("bad_lines   2\n"));
        assertTrue(text.out.contains("errors      3\n"));
        assertTrue(text.out.contains("error_rate  25.00%\n"));
        assertTrue(text.out.contains("from        2026-12-12T00:00:00Z\n"));
        assertTrue(text.out.contains("to          2026-12-12T00:00:59Z\n"));
        assertTrue(text.out.contains("qps         0.203390\n"));
        assertTrue(text.out.contains("p50         18\n"));
        assertTrue(text.out.contains("p95         900\n"));
        assertTrue(text.out.contains("p99         900\n"));
        assertTrue(text.out.contains("200         7\n"));
        assertTrue(text.out.contains("500         3\n"));

        List<String> endpoints = table(text.out, "endpoints");
        assertEquals(
                List.of("GET", "/api/users/{id}", "4", "12.500", "0.067797", "12", "18", "18"),
                columns(endpoints.get(1)));
        assertEquals(
                List.of("POST", "/api/orders", "3", "406.667", "0.050847", "240", "900", "900"),
                columns(endpoints.get(2)));
        List<String> slowest = table(text.out, "slowest");
        assertEquals(6, slowest.size());
        assertEquals(
                List.of("POST", "/api/orders", "3", "406.667", "0.050847", "240", "900", "900"),
                columns(slowest.get(1)));
        assertEquals("GET", columns(slowest.get(5)).get(0));
        assertEquals("/api/users/{id}", columns(slowest.get(5)).get(1));
        assertFalse(slowest.stream().anyMatch(line -> line.contains("/health")));

        Result json = run(new String[] {"--format=json", "samples/access.log"}, "");
        assertEquals(0, json.code);
        Map<?, ?> root = object(Json.parse(json.out));
        assertEquals(12L, root.get("requests"));
        assertEquals(2L, root.get("badLines"));
        assertEquals(3L, root.get("errors"));
        assertEquals(0.25d, ((Number) root.get("errorRate")).doubleValue(), 1e-9);
        assertEquals(18L, object(root.get("latencyMs")).get("p50"));
        assertEquals(900L, object(root.get("latencyMs")).get("p99"));
        assertEquals(7L, object(root.get("status")).get("200"));
        assertEquals(Instant.parse("2026-12-12T00:00:00Z"), Instant.parse(text(root.get("from"))));
        List<?> rows = array(root.get("endpoints"));
        assertEquals(6, rows.size());
        assertEquals("/api/users/{id}", object(rows.get(0)).get("path"));
        List<?> slow = array(root.get("slowest"));
        assertEquals(5, slow.size());
        assertEquals("POST", object(slow.get(0)).get("method"));
    }

    @Test
    void stdinHonorsStatusFilterAndJsonEqualsForm() {
        String input = """
                2026-12-12T00:00:00Z INFO GET /api/a 200 10
                2026-12-12T00:00:01Z INFO GET /api/a 500 120
                2026-12-12T00:00:02Z INFO GET /other 500 80
                2026-12-12T00:00:03Z INFO GET /api/a 503 90
                nope
                """;
        Result result = run(
                new String[] {"--status", "5xx", "--path-prefix", "/api", "--min-latency", "100", "--format", "json"},
                input);
        assertEquals(0, result.code);
        assertEquals("", result.err);
        Map<?, ?> root = object(Json.parse(result.out));
        assertEquals(1L, root.get("requests"));
        assertEquals(1L, root.get("badLines"));
        assertEquals(3L, root.get("filtered"));
        assertEquals(120L, object(root.get("latencyMs")).get("p99"));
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

    private static String text(Object value) {
        if (value instanceof String string) {
            return string;
        }
        throw new AssertionError("not a string: " + value);
    }

    private static Result run(String[] args, String stdin) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        PrintStream stdout = new PrintStream(out, true, StandardCharsets.UTF_8);
        PrintStream stderr = new PrintStream(err, true, StandardCharsets.UTF_8);
        int code = Main.run(
                args,
                new ByteArrayInputStream(stdin.getBytes(StandardCharsets.UTF_8)),
                stdout,
                stderr);
        stdout.flush();
        stderr.flush();
        return new Result(code, out.toString(StandardCharsets.UTF_8), err.toString(StandardCharsets.UTF_8));
    }

    private record Result(int code, String out, String err) {}
}
