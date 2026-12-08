package io.github.gaiyinhuosite.http;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * One parsed request. Header names are stored in lower case. {@link #body()} is the raw
 * {@code Content-Length} bytes, or an empty array when the request has no body.
 */
public final class HttpRequest {

    private final String method;
    private final String target;
    private final String path;
    private final String query;
    private final int minor;
    private final Map<String, List<String>> headers;
    private final byte[] body;

    HttpRequest(
            String method,
            String target,
            String path,
            String query,
            int minor,
            Map<String, List<String>> headers,
            byte[] body) {
        this.method = method;
        this.target = target;
        this.path = path;
        this.query = query;
        this.minor = minor;
        this.headers = headers;
        this.body = body;
    }

    public String method() {
        return method;
    }

    /** Origin-form target as it arrived, including the query string. */
    public String target() {
        return target;
    }

    /** Path used for routing. The query string is not part of it, and percent-encoding is not decoded. */
    public String path() {
        return path;
    }

    public String query() {
        return query;
    }

    public byte[] body() {
        return body;
    }

    /** First value for this header, or null. The lookup ignores the case of {@code name}. */
    public String header(String name) {
        List<String> values = headers.get(Objects.requireNonNull(name, "name").toLowerCase(Locale.ROOT));
        if (values == null || values.isEmpty()) {
            return null;
        }
        return values.get(0);
    }

    public List<String> headers(String name) {
        List<String> values = headers.get(Objects.requireNonNull(name, "name").toLowerCase(Locale.ROOT));
        if (values == null) {
            return List.of();
        }
        return List.copyOf(values);
    }

    /** {@code HTTP/1.1} or {@code HTTP/1.0}, the version we will echo on the status line. */
    public String version() {
        return minor == 0 ? "HTTP/1.0" : "HTTP/1.1";
    }

    /**
     * HTTP/1.1 stays open unless a connection option says {@code close}. HTTP/1.0 closes unless a
     * connection option says {@code keep-alive}. {@code close} wins if both appear.
     */
    public boolean keepAlive() {
        boolean close = false;
        boolean keep = false;
        for (String value : headers.getOrDefault("connection", List.of())) {
            for (String token : value.split(",")) {
                String name = token.trim().toLowerCase(Locale.ROOT);
                if ("close".equals(name)) {
                    close = true;
                } else if ("keep-alive".equals(name)) {
                    keep = true;
                }
            }
        }
        if (close) {
            return false;
        }
        return minor >= 1 || keep;
    }
}
