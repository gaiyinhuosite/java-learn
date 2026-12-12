package io.github.gaiyinhuosite.log;

import java.time.Instant;
import java.util.Objects;
import java.util.regex.Pattern;

/** One parsed request. {@code path} has no query string and no fragment. */
public record LogRecord(
        Instant time,
        String level,
        String method,
        String path,
        int status,
        long latencyMs) {

    private static final Pattern METHOD = Pattern.compile("[A-Z][A-Z0-9]*");

    public LogRecord {
        Objects.requireNonNull(time, "time");
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(method, "method");
        Objects.requireNonNull(path, "path");
        if (level.isBlank()) {
            throw new IllegalArgumentException("level is blank");
        }
        if (!METHOD.matcher(method).matches()) {
            throw new IllegalArgumentException("method: " + method);
        }
        if (path.isEmpty() || path.charAt(0) != '/') {
            throw new IllegalArgumentException("path: " + path);
        }
        if (status < 100 || status > 599) {
            throw new IllegalArgumentException("status: " + status);
        }
        if (latencyMs < 0) {
            throw new IllegalArgumentException("latencyMs: " + latencyMs);
        }
    }
}
