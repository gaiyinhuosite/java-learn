package io.github.gaiyinhuosite.minihttp;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Built-in middleware. The first element of the list passed to {@link MiniHttpServer#start} is the
 * outermost layer: it sees the status the inner layers settled on.
 *
 * <p>A useful order is logging, then {@link #exceptions()}, then {@link #timing()}.
 */
public final class Middlewares {

    private static final Logger LOG = Logger.getLogger(Middlewares.class.getName());

    private Middlewares() {
    }

    /** Writes {@code METHOD path status elapsed} after the inner handler returns. */
    public static Middleware logging() {
        return logging(Middlewares::logAccess);
    }

    public static Middleware logging(Consumer<String> sink) {
        Objects.requireNonNull(sink, "sink");
        return (exchange, next) -> {
            long start = System.nanoTime();
            try {
                next.handle(exchange);
            } finally {
                long millis = Math.max(0L, (System.nanoTime() - start) / 1_000_000L);
                HttpRequest request = exchange.request();
                sink.accept(request.method() + " " + request.path() + " "
                        + exchange.response().status() + " " + millis + "ms");
            }
        };
    }

    /** Sets {@code X-Response-Time} to the handler duration in whole milliseconds. */
    public static Middleware timing() {
        return (exchange, next) -> {
            long start = System.nanoTime();
            try {
                next.handle(exchange);
            } finally {
                long millis = Math.max(0L, (System.nanoTime() - start) / 1_000_000L);
                exchange.response().header("X-Response-Time", millis + "ms");
            }
        };
    }

    /**
     * Turns a thrown exception into {@code 500} with a fixed body. Headers already set by an inner
     * layer, including {@code X-Response-Time}, are kept. The request was fully framed, so
     * keep-alive stays as the request asked.
     */
    public static Middleware exceptions() {
        return (exchange, next) -> {
            try {
                next.handle(exchange);
            } catch (Exception ex) {
                logFailure(ex);
                exchange.response().status(500).text("internal server error");
            }
        };
    }

    static Handler compose(List<Middleware> middleware, Handler terminal) {
        Objects.requireNonNull(middleware, "middleware");
        Objects.requireNonNull(terminal, "terminal");
        Handler current = terminal;
        for (int i = middleware.size() - 1; i >= 0; i--) {
            Middleware layer = Objects.requireNonNull(middleware.get(i), "middleware");
            Handler next = current;
            current = exchange -> layer.handle(exchange, next);
        }
        return current;
    }

    private static void logAccess(String line) {
        LOG.info(line);
    }

    private static void logFailure(Exception ex) {
        LOG.log(Level.WARNING, "request failed: {0}", ex.toString());
    }
}
