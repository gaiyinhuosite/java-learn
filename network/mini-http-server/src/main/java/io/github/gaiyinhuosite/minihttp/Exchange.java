package io.github.gaiyinhuosite.minihttp;

import java.util.Map;
import java.util.Objects;

/**
 * The request and the response for a single dispatch. Path parameters are filled in by the router
 * before the route handler runs.
 */
public final class Exchange {

    private final HttpRequest request;
    private final HttpResponse response;
    private Map<String, String> pathParams = Map.of();

    Exchange(HttpRequest request, HttpResponse response) {
        this.request = Objects.requireNonNull(request, "request");
        this.response = Objects.requireNonNull(response, "response");
    }

    public HttpRequest request() {
        return request;
    }

    public HttpResponse response() {
        return response;
    }

    /** Decoded value captured by {@code :name}, or null when this route did not capture it. */
    public String pathParam(String name) {
        return pathParams.get(Objects.requireNonNull(name, "name"));
    }

    public String queryParam(String name) {
        return request.queryParam(name);
    }

    void pathParams(Map<String, String> pathParams) {
        this.pathParams = Objects.requireNonNull(pathParams, "pathParams");
    }
}
