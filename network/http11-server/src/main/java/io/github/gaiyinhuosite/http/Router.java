package io.github.gaiyinhuosite.http;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Exact match on method plus path. The path is the origin-form path with the query string removed.
 *
 * <p>A missing path is 404. A known path with some other method is 405 and lists the registered
 * methods in {@code Allow}, in alphabetical order. Methods are case-sensitive and must be
 * registered in uppercase; {@code get} does not match {@code GET}.
 */
public final class Router {

    private final Map<String, Map<String, Handler>> routes;

    private Router(Map<String, Map<String, Handler>> routes) {
        this.routes = routes;
    }

    public static Builder builder() {
        return new Builder();
    }

    public static Router defaults() {
        return builder().withDefaults().build();
    }

    public HttpResponse dispatch(HttpRequest request) throws Exception {
        Map<String, Handler> methods = routes.get(request.path());
        if (methods == null) {
            return HttpResponse.text(404, "Not Found", "not found");
        }
        Handler handler = methods.get(request.method());
        if (handler == null) {
            HttpResponse response = HttpResponse.text(405, "Method Not Allowed", "method not allowed");
            response.header("Allow", String.join(", ", methods.keySet()));
            return response;
        }
        HttpResponse response = handler.handle(request);
        if (response == null) {
            return HttpResponse.text(500, "Internal Server Error", "error");
        }
        return response;
    }

    /** Handles one request. Throw {@link InterruptedException} when the server is shutting down. */
    @FunctionalInterface
    public interface Handler {
        HttpResponse handle(HttpRequest request) throws Exception;
    }

    public static final class Builder {

        private final Map<String, Map<String, Handler>> routes = new LinkedHashMap<>();

        public Builder withDefaults() {
            return get("/health", request -> HttpResponse.text(200, "OK", "ok")).post("/echo", Builder::echo);
        }

        public Builder get(String path, Handler handler) {
            return route("GET", path, handler);
        }

        public Builder post(String path, Handler handler) {
            return route("POST", path, handler);
        }

        public Builder route(String method, String path, Handler handler) {
            Objects.requireNonNull(method, "method");
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(handler, "handler");
            if (!HttpTokens.isToken(method) || hasLowerCase(method)) {
                throw new IllegalArgumentException("method");
            }
            if (path.length() < 1 || path.charAt(0) != '/' || path.indexOf('?') >= 0 || path.indexOf(' ') >= 0) {
                throw new IllegalArgumentException("path");
            }
            Map<String, Handler> methods = routes.computeIfAbsent(path, key -> new TreeMap<>());
            if (methods.putIfAbsent(method, handler) != null) {
                throw new IllegalStateException(method + " " + path);
            }
            return this;
        }

        public Router build() {
            Map<String, Map<String, Handler>> frozen = new LinkedHashMap<>();
            for (Map.Entry<String, Map<String, Handler>> entry : routes.entrySet()) {
                frozen.put(entry.getKey(), Collections.unmodifiableMap(new TreeMap<>(entry.getValue())));
            }
            return new Router(Collections.unmodifiableMap(frozen));
        }

        private static boolean hasLowerCase(String method) {
            for (int i = 0; i < method.length(); i++) {
                char c = method.charAt(i);
                if (c >= 'a' && c <= 'z') {
                    return true;
                }
            }
            return false;
        }

        private static HttpResponse echo(HttpRequest request) {
            String type = request.header("content-type");
            if (type == null || !HttpResponse.isVisibleHeaderValue(type) || type.isEmpty()) {
                type = "application/octet-stream";
            }
            return HttpResponse.bytes(200, "OK", request.body(), type);
        }
    }
}
