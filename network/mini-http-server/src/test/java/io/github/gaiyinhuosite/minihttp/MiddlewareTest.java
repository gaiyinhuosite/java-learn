package io.github.gaiyinhuosite.minihttp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

@Timeout(5)
class MiddlewareTest {

    @Test
    void layersRunOutsideIn() throws Exception {
        List<String> trace = new ArrayList<>();
        Middleware first = (exchange, next) -> {
            trace.add("a-before");
            next.handle(exchange);
            trace.add("a-after");
        };
        Middleware second = (exchange, next) -> {
            trace.add("b-before");
            next.handle(exchange);
            trace.add("b-after");
        };
        Handler chain = Middlewares.compose(List.of(first, second), exchange -> trace.add("handler"));
        chain.handle(exchange());
        assertEquals(List.of("a-before", "b-before", "handler", "b-after", "a-after"), trace);
    }

    @Test
    void timingAndLoggingSeeTheFinalStatusAfterAnException() throws Exception {
        List<String> lines = new ArrayList<>();
        Handler chain = Middlewares.compose(
                List.of(Middlewares.logging(lines::add), Middlewares.exceptions(), Middlewares.timing()),
                exchange -> {
                    exchange.response().text("nope");
                    throw new IllegalStateException("secret-token");
                });
        Exchange exchange = exchange();
        chain.handle(exchange);
        assertEquals(500, exchange.response().status());
        assertEquals("internal server error", text(exchange.response()));
        assertTrue(exchange.response().header("X-Response-Time").matches("\\d+ms"));
        assertEquals(1, lines.size());
        assertTrue(lines.get(0).startsWith("GET /health 500 "));
        assertTrue(lines.get(0).endsWith("ms"));
    }

    private static Exchange exchange() {
        byte[] raw = "GET /health HTTP/1.1\r\nHost: localhost\r\n\r\n".getBytes(StandardCharsets.US_ASCII);
        HttpRequest request = new RequestParser(8192, 32 * 1024, 1024).parse(raw, raw.length).request();
        return new Exchange(request, new HttpResponse());
    }

    private static String text(HttpResponse response) {
        return new String(response.body(), StandardCharsets.UTF_8);
    }
}
