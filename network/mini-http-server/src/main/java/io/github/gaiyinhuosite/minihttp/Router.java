package io.github.gaiyinhuosite.minihttp;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * Method and path dispatch. A literal segment outranks a path parameter, and a path parameter
 * outranks the static-file prefix. {@code /users/me} wins over {@code /users/:id}.
 */
public final class Router {

    private final List<Route> routes;

    private Router(List<Route> routes) {
        this.routes = List.copyOf(routes);
    }

    public static Builder builder() {
        return new Builder();
    }

    public void dispatch(Exchange exchange) throws Exception {
        Match match = find(exchange.request().method(), exchange.request().path());
        if (match.kind() == Match.Kind.NOT_FOUND) {
            exchange.response().status(404).text("not found");
            return;
        }
        if (match.kind() == Match.Kind.METHOD_NOT_ALLOWED) {
            exchange.response().status(405).header("Allow", match.allow()).text("method not allowed");
            return;
        }
        exchange.pathParams(match.pathParams());
        match.handler().handle(exchange);
    }

    public Match find(String method, String path) {
        Objects.requireNonNull(method, "method");
        Objects.requireNonNull(path, "path");
        Route best = null;
        Map<String, String> bestParams = Map.of();
        TreeSet<String> allowed = new TreeSet<>();
        for (Route route : routes) {
            Map<String, String> params = route.match(path);
            if (params == null) {
                continue;
            }
            allowed.add(route.method);
            if (!route.method.equals(method)) {
                continue;
            }
            if (best == null || route.outranks(best)) {
                best = route;
                bestParams = params;
            }
        }
        if (best != null) {
            return Match.found(best.handler, bestParams);
        }
        if (allowed.isEmpty()) {
            return Match.notFound();
        }
        return Match.notAllowed(String.join(", ", allowed));
    }

    /** Result of matching one method and path. */
    public static final class Match {

        /** How {@link Router#find} classified the request. */
        public enum Kind {
            FOUND,
            NOT_FOUND,
            METHOD_NOT_ALLOWED
        }

        private final Kind kind;
        private final Handler handler;
        private final Map<String, String> pathParams;
        private final String allow;

        private Match(Kind kind, Handler handler, Map<String, String> pathParams, String allow) {
            this.kind = kind;
            this.handler = handler;
            this.pathParams = pathParams;
            this.allow = allow;
        }

        static Match found(Handler handler, Map<String, String> pathParams) {
            return new Match(Kind.FOUND, handler, pathParams, null);
        }

        static Match notFound() {
            return new Match(Kind.NOT_FOUND, null, Map.of(), null);
        }

        static Match notAllowed(String allow) {
            return new Match(Kind.METHOD_NOT_ALLOWED, null, Map.of(), allow);
        }

        public Kind kind() {
            return kind;
        }

        public Handler handler() {
            return handler;
        }

        public Map<String, String> pathParams() {
            return pathParams;
        }

        /** Comma-separated methods, sorted, when {@link #kind()} is {@link Kind#METHOD_NOT_ALLOWED}. */
        public String allow() {
            return allow;
        }
    }

    /** Collects routes. {@link #build()} freezes them. */
    public static final class Builder {

        private final List<Route> routes = new ArrayList<>();

        public Builder get(String pattern, Handler handler) {
            return route("GET", pattern, handler);
        }

        public Builder post(String pattern, Handler handler) {
            return route("POST", pattern, handler);
        }

        public Builder put(String pattern, Handler handler) {
            return route("PUT", pattern, handler);
        }

        public Builder delete(String pattern, Handler handler) {
            return route("DELETE", pattern, handler);
        }

        public Builder route(String method, String pattern, Handler handler) {
            routes.add(Route.pattern(method, pattern, handler));
            return this;
        }

        /** Serves files under {@code directory} for {@code GET prefix} and {@code GET prefix/**}. */
        public Builder files(String prefix, Path directory) {
            routes.add(Route.files(prefix, directory));
            return this;
        }

        public Router build() {
            return new Router(routes);
        }
    }

    private static final class Route {

        private final String method;
        private final String[] literals;
        private final String[] names;
        private final boolean wildcard;
        private final int score;
        private final Handler handler;

        private Route(
                String method,
                String[] literals,
                String[] names,
                boolean wildcard,
                int score,
                Handler handler) {
            this.method = method;
            this.literals = literals;
            this.names = names;
            this.wildcard = wildcard;
            this.score = score;
            this.handler = handler;
        }

        static Route pattern(String method, String pattern, Handler handler) {
            validateMethod(method);
            Objects.requireNonNull(pattern, "pattern");
            Objects.requireNonNull(handler, "handler");
            if (!pattern.startsWith("/") || pattern.indexOf('?') >= 0 || pattern.indexOf(' ') >= 0) {
                throw new IllegalArgumentException("pattern");
            }
            String[] segments = HttpPaths.segments(pattern);
            String[] literals = new String[segments.length];
            String[] names = new String[segments.length];
            Set<String> seen = new HashSet<>();
            int score = 0;
            for (int i = 0; i < segments.length; i++) {
                String segment = segments[i];
                if (segment.isEmpty() || segment.indexOf('/') >= 0) {
                    throw new IllegalArgumentException("pattern");
                }
                if (segment.startsWith(":")) {
                    String name = segment.substring(1);
                    if (!name.matches("[A-Za-z_][A-Za-z0-9_]*") || !seen.add(name)) {
                        throw new IllegalArgumentException("pattern");
                    }
                    names[i] = name;
                    score += 1;
                } else {
                    if (segment.indexOf(':') >= 0) {
                        throw new IllegalArgumentException("pattern");
                    }
                    literals[i] = segment;
                    score += 2;
                }
            }
            return new Route(method, literals, names, false, score, handler);
        }

        static Route files(String prefix, Path directory) {
            Objects.requireNonNull(prefix, "prefix");
            if (!prefix.startsWith("/")
                    || prefix.endsWith("/")
                    || prefix.equals("/")
                    || prefix.indexOf("//") >= 0
                    || prefix.indexOf(':') >= 0
                    || prefix.indexOf("..") >= 0) {
                throw new IllegalArgumentException("prefix");
            }
            StaticFileHandler handler = new StaticFileHandler(directory, prefix);
            String[] segments = HttpPaths.segments(prefix);
            String[] literals = new String[segments.length];
            int score = 0;
            for (int i = 0; i < segments.length; i++) {
                if (segments[i].isEmpty()) {
                    throw new IllegalArgumentException("prefix");
                }
                literals[i] = segments[i];
                score += 2;
            }
            return new Route("GET", literals, new String[segments.length], true, score, handler);
        }

        boolean outranks(Route other) {
            if (score != other.score) {
                return score > other.score;
            }
            return other.wildcard && !wildcard;
        }

        Map<String, String> match(String path) {
            String[] parts = HttpPaths.segments(path);
            if (wildcard) {
                if (parts.length < literals.length) {
                    return null;
                }
                for (int i = 0; i < literals.length; i++) {
                    if (!literals[i].equals(parts[i])) {
                        return null;
                    }
                }
                return Map.of();
            }
            if (parts.length != literals.length) {
                return null;
            }
            Map<String, String> params = new LinkedHashMap<>();
            for (int i = 0; i < parts.length; i++) {
                if (names[i] != null) {
                    if (parts[i].isEmpty()) {
                        return null;
                    }
                    params.put(names[i], parts[i]);
                } else if (!literals[i].equals(parts[i])) {
                    return null;
                }
            }
            return params.isEmpty() ? Map.of() : Map.copyOf(params);
        }

        private static void validateMethod(String method) {
            Objects.requireNonNull(method, "method");
            if (method.isEmpty() || !method.equals(method.toUpperCase(Locale.ROOT))) {
                throw new IllegalArgumentException("method");
            }
            for (int i = 0; i < method.length(); i++) {
                char c = method.charAt(i);
                if (c < 'A' || c > 'Z') {
                    throw new IllegalArgumentException("method");
                }
            }
        }
    }
}
