package io.github.gaiyinhuosite.log;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses one log line. Blank lines, JSONL objects, a plain {@code time level METHOD path status
 * latency} line, and an nginx combined line with a trailing {@code $request_time} in seconds are
 * recognized. Anything else is {@link ParseResult.Invalid}. A failure does not throw.
 */
public final class LogLineParser {

    private static final Pattern PLAIN = Pattern.compile(
            "^(\\S+)\\s+([A-Za-z]+)\\s+([A-Za-z][A-Za-z0-9]*)\\s+(\\S+)\\s+(\\d{3})\\s+(\\d+)(?:[mM][sS])?$");
    private static final Pattern NGINX = Pattern.compile(
            "^(\\S+) \\S+ \\S+ \\[([^\\]]+)] \"([A-Za-z][A-Za-z0-9]*) (\\S+) [^\"]*\" (\\d{3}) \\S+ \"[^\"]*\" \"[^\"]*\" (\\S+)$");
    private static final Pattern SECONDS = Pattern.compile("[0-9]+(?:\\.[0-9]+)?");
    private static final DateTimeFormatter NGINX_TIME =
            DateTimeFormatter.ofPattern("dd/MMM/yyyy:HH:mm:ss Z", Locale.US);
    private static final Set<String> LEVELS = Set.of(
            "TRACE", "DEBUG", "INFO", "WARN", "WARNING", "ERROR", "FATAL", "SEVERE");

    private LogLineParser() {}

    public static ParseResult parse(String line) {
        String text = visible(line);
        if (text.isEmpty()) {
            return new ParseResult.Blank();
        }
        try {
            if (text.charAt(0) == '{') {
                return parseJson(text);
            }
            ParseResult plain = parsePlain(text);
            if (plain != null) {
                return plain;
            }
            ParseResult nginx = parseNginx(text);
            if (nginx != null) {
                return nginx;
            }
            return new ParseResult.Invalid();
        } catch (IllegalArgumentException | DateTimeParseException | ArithmeticException failure) {
            return new ParseResult.Invalid();
        }
    }

    /** Trims the line and drops one leading UTF-8 BOM. */
    static String visible(String line) {
        if (line == null) {
            return "";
        }
        String text = line;
        if (!text.isEmpty() && text.charAt(0) == '\uFEFF') {
            text = text.substring(1);
        }
        return text.trim();
    }

    private static ParseResult parseJson(String text) {
        if (!(Json.parse(text) instanceof Map<?, ?> map)) {
            return new ParseResult.Invalid();
        }
        Instant time = timeValue(field(map, "timestamp", "time", "ts", "@timestamp"));
        String method = methodValue(field(map, "method", "httpMethod", "http_method"));
        String path = pathValue(field(map, "path", "uri", "url"));
        int status = statusValue(field(map, "status", "statusCode", "status_code"));
        long latency = latencyValue(field(
                map,
                "latency_ms",
                "latencyMs",
                "duration_ms",
                "durationMs",
                "elapsed_ms",
                "elapsedMs"));
        String level = levelValue(field(map, "level", "severity"), status);
        return new ParseResult.Ok(new LogRecord(time, level, method, path, status, latency));
    }

    private static ParseResult parsePlain(String text) {
        Matcher matcher = PLAIN.matcher(text);
        if (!matcher.matches()) {
            return null;
        }
        String level = matcher.group(2).toUpperCase(Locale.ROOT);
        if (!LEVELS.contains(level)) {
            return null;
        }
        try {
            Instant time = Timestamps.parseIso(matcher.group(1));
            String method = matcher.group(3).toUpperCase(Locale.ROOT);
            String path = pathValue(matcher.group(4));
            int status = statusValue(matcher.group(5));
            long latency = Long.parseLong(matcher.group(6));
            if (latency < 0) {
                return new ParseResult.Invalid();
            }
            return new ParseResult.Ok(new LogRecord(time, canonicalLevel(level), method, path, status, latency));
        } catch (IllegalArgumentException | DateTimeParseException | ArithmeticException failure) {
            return new ParseResult.Invalid();
        }
    }

    private static ParseResult parseNginx(String text) {
        Matcher matcher = NGINX.matcher(text);
        if (!matcher.matches()) {
            return null;
        }
        try {
            Instant time = OffsetDateTime.parse(matcher.group(2), NGINX_TIME).toInstant();
            String method = matcher.group(3).toUpperCase(Locale.ROOT);
            String path = pathValue(matcher.group(4));
            int status = statusValue(matcher.group(5));
            long latency = secondsToMillis(matcher.group(6));
            return new ParseResult.Ok(
                    new LogRecord(time, levelForStatus(status), method, path, status, latency));
        } catch (IllegalArgumentException | DateTimeParseException | ArithmeticException failure) {
            return new ParseResult.Invalid();
        }
    }

    private static long secondsToMillis(String token) {
        if (!SECONDS.matcher(token).matches()) {
            throw new IllegalArgumentException("request time: " + token);
        }
        BigDecimal millis = new BigDecimal(token).movePointRight(3).setScale(0, RoundingMode.HALF_UP);
        long value = millis.longValueExact();
        if (value < 0) {
            throw new IllegalArgumentException("request time: " + token);
        }
        return value;
    }

    private static Object field(Map<?, ?> map, String... keys) {
        for (String key : keys) {
            if (map.containsKey(key)) {
                return map.get(key);
            }
        }
        return null;
    }

    private static Instant timeValue(Object value) {
        if (value instanceof String text) {
            return Timestamps.parseIso(text);
        }
        Long epoch = integral(value);
        if (epoch == null) {
            throw new IllegalArgumentException("missing time");
        }
        return Timestamps.parseEpoch(epoch);
    }

    private static String methodValue(Object value) {
        if (!(value instanceof String text)) {
            throw new IllegalArgumentException("missing method");
        }
        return text.trim().toUpperCase(Locale.ROOT);
    }

    private static String pathValue(Object value) {
        if (!(value instanceof String text)) {
            throw new IllegalArgumentException("missing path");
        }
        String path = PathNormalizer.extract(text);
        if (path.isEmpty()) {
            throw new IllegalArgumentException("path: " + text);
        }
        return path;
    }

    private static int statusValue(Object value) {
        Long status = integral(value);
        if (status == null) {
            throw new IllegalArgumentException("missing status");
        }
        if (status < 100 || status > 599) {
            throw new IllegalArgumentException("status: " + status);
        }
        return status.intValue();
    }

    private static long latencyValue(Object value) {
        Long latency = rounded(value);
        if (latency == null || latency < 0) {
            throw new IllegalArgumentException("latency: " + value);
        }
        return latency;
    }

    private static String levelValue(Object value, int status) {
        if (value == null) {
            return levelForStatus(status);
        }
        if (!(value instanceof String text) || text.isBlank()) {
            return levelForStatus(status);
        }
        return canonicalLevel(text.trim().toUpperCase(Locale.ROOT));
    }

    private static String canonicalLevel(String level) {
        return switch (level) {
            case "WARNING" -> "WARN";
            case "FATAL", "SEVERE" -> "ERROR";
            default -> level;
        };
    }

    static String levelForStatus(int status) {
        if (status >= 500) {
            return "ERROR";
        }
        if (status >= 400) {
            return "WARN";
        }
        return "INFO";
    }

    private static Long integral(Object value) {
        if (value instanceof Long number) {
            return number;
        }
        if (value instanceof Double number) {
            if (number.isNaN() || number.isInfinite() || number != Math.rint(number)) {
                return null;
            }
            if (number < Long.MIN_VALUE || number > Long.MAX_VALUE) {
                return null;
            }
            return number.longValue();
        }
        if (value instanceof String text) {
            try {
                return new BigDecimal(text.trim()).stripTrailingZeros().longValueExact();
            } catch (ArithmeticException | NumberFormatException failure) {
                return null;
            }
        }
        return null;
    }

    private static Long rounded(Object value) {
        if (value instanceof Long number) {
            return number;
        }
        if (value instanceof Double number) {
            if (number.isNaN() || number.isInfinite()) {
                return null;
            }
            return Math.round(number);
        }
        if (value instanceof String text) {
            try {
                return new BigDecimal(text.trim()).setScale(0, RoundingMode.HALF_UP).longValueExact();
            } catch (ArithmeticException | NumberFormatException failure) {
                return null;
            }
        }
        return null;
    }

    /** Outcome of {@link #parse(String)}. */
    public sealed interface ParseResult {

        /** The line had no characters after trim. Not a bad line. */
        record Blank() implements ParseResult {}

        /** The line was not a log record, or a required field was unusable. */
        record Invalid() implements ParseResult {}

        /** A complete record. */
        record Ok(LogRecord record) implements ParseResult {
            public Ok {
                Objects.requireNonNull(record, "record");
            }
        }
    }
}
