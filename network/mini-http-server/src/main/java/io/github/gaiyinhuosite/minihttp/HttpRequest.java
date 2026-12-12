package io.github.gaiyinhuosite.minihttp;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * One parsed HTTP/1.x request. Header names are lower case. {@link #body()} is the raw
 * {@code Content-Length} bytes, or an empty array when the request has no body.
 */
public final class HttpRequest {

    private final String method;
    private final String target;
    private final String path;
    private final String query;
    private final String version;
    private final Map<String, List<String>> queryParameters;
    private final Map<String, List<String>> headers;
    private final byte[] body;
    private final boolean keepAlive;

    HttpRequest(
            String method,
            String target,
            String path,
            String query,
            String version,
            Map<String, List<String>> queryParameters,
            Map<String, List<String>> headers,
            byte[] body,
            boolean keepAlive) {
        this.method = method;
        this.target = target;
        this.path = path;
        this.query = query;
        this.version = version;
        this.queryParameters = queryParameters;
        this.headers = headers;
        this.body = body;
        this.keepAlive = keepAlive;
    }

    public String method() {
        return method;
    }

    /** Origin-form target as it arrived, including the query string. */
    public String target() {
        return target;
    }

    /**
     * Decoded path used for routing. The query string is not part of it. A trailing slash is
     * removed, except on {@code /}.
     */
    public String path() {
        return path;
    }

    /** Raw query string without the leading {@code ?}, or an empty string. */
    public String query() {
        return query;
    }

    public String version() {
        return version;
    }

    /** First decoded query value, or null when the name is absent. */
    public String queryParam(String name) {
        List<String> values = queryParameters.get(Objects.requireNonNull(name, "name"));
        if (values == null || values.isEmpty()) {
            return null;
        }
        return values.get(0);
    }

    public List<String> queryParams(String name) {
        List<String> values = queryParameters.get(Objects.requireNonNull(name, "name"));
        if (values == null) {
            return List.of();
        }
        return values;
    }

    public Map<String, List<String>> queryParameters() {
        return queryParameters;
    }

    /** The raw body. Callers must not modify the array. */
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
        return values;
    }

    /**
     * HTTP/1.1 stays open unless a connection option says {@code close}. HTTP/1.0 closes unless a
     * connection option says {@code keep-alive}. {@code close} wins when both appear.
     */
    public boolean keepAlive() {
        return keepAlive;
    }
}
