package io.github.gaiyinhuosite.log;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class LogLineParserTest {

    @Test
    void parsesJsonlAliasesEpochRoundingAndExplicitLevel() {
        LogLineParser.ParseResult.Ok aliases = ok(
                "{\"timestamp\":\"2026-12-12T08:00:00+08:00\",\"severity\":\"warning\","
                        + "\"http_method\":\"get\",\"uri\":\"https://example.com/api/users/5?x=1#top\","
                        + "\"status_code\":\"404\",\"duration_ms\":\"12.4\",\"extra\":{\"a\":1},\"tags\":[\"x\"]}");
        assertEquals(Instant.parse("2026-12-12T00:00:00Z"), aliases.record().time());
        assertEquals("WARN", aliases.record().level());
        assertEquals("GET", aliases.record().method());
        assertEquals("/api/users/5", aliases.record().path());
        assertEquals(404, aliases.record().status());
        assertEquals(12L, aliases.record().latencyMs());

        LogLineParser.ParseResult.Ok preferred = ok(
                "{\"timestamp\":\"2026-12-12T00:00:01Z\",\"ts\":\"2026-12-12T00:00:09Z\","
                        + "\"method\":\"POST\",\"path\":\"/api/orders\",\"status\":201,\"latency_ms\":12.5}");
        assertEquals(Instant.parse("2026-12-12T00:00:01Z"), preferred.record().time());
        assertEquals(13L, preferred.record().latencyMs());
        assertEquals("INFO", preferred.record().level());

        Instant time = Instant.parse("2026-12-12T00:00:00Z");
        LogLineParser.ParseResult.Ok millis = ok("{\"ts\":" + time.toEpochMilli()
                + ",\"method\":\"GET\",\"path\":\"/health\",\"status\":200,\"elapsedMs\":3}");
        LogLineParser.ParseResult.Ok seconds = ok("{\"@timestamp\":" + time.getEpochSecond()
                + ",\"method\":\"GET\",\"url\":\"/health?q=1\",\"status\":200,\"latencyMs\":4,"
                + "\"level\":\"debug\"}");
        assertEquals(time, millis.record().time());
        assertEquals(3L, millis.record().latencyMs());
        assertEquals(time, seconds.record().time());
        assertEquals("DEBUG", seconds.record().level());

        LogLineParser.ParseResult.Ok explicit = ok(
                "{\"time\":\"2026-12-12T00:00:00.123Z\",\"method\":\"POST\",\"path\":\"\\/api\\/a\\\"b\","
                        + "\"status\":500,\"latency_ms\":8,\"level\":\"DEBUG\"}");
        assertEquals(Instant.parse("2026-12-12T00:00:00.123Z"), explicit.record().time());
        assertEquals("/api/a\"b", explicit.record().path());
        assertEquals("DEBUG", explicit.record().level());
    }

    @Test
    void parsesPlainLineAndNginxRequestTime() {
        LogLineParser.ParseResult.Ok plain = ok("2026-12-12T00:00:15Z warning delete /api/users/3?x=1 500 100ms");
        assertEquals("WARN", plain.record().level());
        assertEquals("DELETE", plain.record().method());
        assertEquals("/api/users/3", plain.record().path());
        assertEquals(500, plain.record().status());
        assertEquals(100L, plain.record().latencyMs());

        LogLineParser.ParseResult.Ok nginx = ok(nginx("12/Dec/2026:00:00:40 +0000", "GET", "/api/users/9?x=1", 200, "0.015"));
        assertEquals(Instant.parse("2026-12-12T00:00:40Z"), nginx.record().time());
        assertEquals("INFO", nginx.record().level());
        assertEquals("/api/users/9", nginx.record().path());
        assertEquals(15L, nginx.record().latencyMs());

        assertEquals(0L, ok(nginx("12/Dec/2026:00:00:40 +0000", "GET", "/health", 204, "0.0004")).record().latencyMs());
        assertEquals(1L, ok(nginx("12/Dec/2026:00:00:40 +0000", "GET", "/health", 200, "0.0005")).record().latencyMs());
        assertEquals("WARN", ok(nginx("12/Dec/2026:00:00:40 +0000", "GET", "/missing", 404, "0.001")).record().level());
        assertEquals("ERROR", ok(nginx("12/Dec/2026:00:00:40 +0000", "POST", "/api/orders", 500, "0.900")).record().level());
        assertEquals(900L, ok(nginx("12/Dec/2026:00:00:40 +0000", "POST", "/api/orders", 500, "0.900")).record().latencyMs());
    }

    @Test
    void blankIsNotInvalidAndBadLinesDoNotThrow() {
        assertInstanceOf(LogLineParser.ParseResult.Blank.class, LogLineParser.parse("  \t"));
        assertInstanceOf(LogLineParser.ParseResult.Blank.class, LogLineParser.parse(null));
        assertInstanceOf(LogLineParser.ParseResult.Invalid.class, LogLineParser.parse("this is not a log line"));
        assertInstanceOf(LogLineParser.ParseResult.Invalid.class, LogLineParser.parse("{"));
        assertInstanceOf(LogLineParser.ParseResult.Invalid.class, LogLineParser.parse("{\"method\":\"GET\"}"));
        assertInstanceOf(LogLineParser.ParseResult.Invalid.class, LogLineParser.parse(
                "{\"timestamp\":\"2026-12-12T00:00:00Z\",\"method\":\"GET\",\"path\":\"/health\",\"status\":99,\"latency_ms\":1}"));
        assertInstanceOf(LogLineParser.ParseResult.Invalid.class, LogLineParser.parse(
                "{\"timestamp\":\"2026-12-12T00:00:00Z\",\"method\":\"GET\",\"path\":\"/health\",\"status\":200,\"latency_ms\":-1}"));
        assertInstanceOf(LogLineParser.ParseResult.Invalid.class, LogLineParser.parse(
                "{\"timestamp\":\"2026-12-12T00:00:00Z\",\"method\":\"GET\",\"path\":\"health\",\"status\":200,\"latency_ms\":1}"));
        assertInstanceOf(LogLineParser.ParseResult.Invalid.class, LogLineParser.parse("2026-12-12T00:00:00Z GET /health 200 1"));
        assertInstanceOf(
                LogLineParser.ParseResult.Ok.class,
                LogLineParser.parse("\uFEFF{\"timestamp\":\"2026-12-12T00:00:00Z\",\"method\":\"GET\","
                        + "\"path\":\"/health\",\"status\":200,\"latency_ms\":1}"));
    }

    @Test
    void stripsQueryBeforeNormalizationCanSeeTheId() {
        LogLineParser.ParseResult.Ok parsed = ok(
                "2026-12-12T00:00:00Z INFO GET /api/users/42/orders/7?x=1 200 9");
        assertEquals("/api/users/42/orders/7", parsed.record().path());
        assertEquals("/api/users/{id}/orders/{id}", PathNormalizer.normalize(parsed.record().path()));
    }

    private static LogLineParser.ParseResult.Ok ok(String line) {
        return assertInstanceOf(LogLineParser.ParseResult.Ok.class, LogLineParser.parse(line));
    }

    private static String nginx(String time, String method, String path, int status, String seconds) {
        return "10.0.0.8 - - [" + time + "] \"" + method + " " + path + " HTTP/1.1\" " + status
                + " 10 \"-\" \"curl/8.0\" " + seconds;
    }

    @Test
    void keepsGoingPastABadLineWhenAggregating() {
        Analyzer analyzer = new Analyzer(RecordFilter.all());
        analyzer.accept("not a log");
        analyzer.accept("2026-12-12T00:00:00Z INFO GET /health 200 4");
        analyzer.accept("{\"timestamp\":\"nope\"}");
        analyzer.accept("   ");
        analyzer.accept("2026-12-12T00:00:01Z INFO GET /health 200 6");
        Report report = analyzer.report(5);
        assertEquals(2, report.requests());
        assertEquals(2, report.badLines());
        assertEquals(0, report.filtered());
        assertEquals(5.0, report.endpoints().get(0).avgMs(), 0.0);
    }
}
