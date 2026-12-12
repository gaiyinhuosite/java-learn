package io.github.gaiyinhuosite.minihttp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

@Timeout(5)
class RouterTest {

    @TempDir
    Path temp;

    @Test
    void literalRouteBeatsPathParameter() throws Exception {
        AtomicReference<String> seen = new AtomicReference<>();
        Router router = Router.builder()
                .get("/users/:id", exchange -> seen.set("param:" + exchange.pathParam("id")))
                .get("/users/me", exchange -> seen.set("special"))
                .get("/users/:id/orders/:orderId", exchange -> seen.set(
                        exchange.pathParam("id") + "/" + exchange.pathParam("orderId")))
                .build();

        Router.Match me = router.find("GET", "/users/me");
        assertEquals(Router.Match.Kind.FOUND, me.kind());
        dispatch(router, "GET", "/users/me");
        assertEquals("special", seen.get());

        dispatch(router, "GET", "/users/42");
        assertEquals("param:42", seen.get());
        assertNull(router.find("GET", "/users/42").pathParams().get("missing"));

        dispatch(router, "GET", "/users/7/orders/9/");
        assertEquals("7/9", seen.get());
    }

    @Test
    void unknownPathAndMethod() {
        Router router = Router.builder()
                .get("/health", exchange -> exchange.response().text("ok"))
                .post("/echo", exchange -> exchange.response().text("echo"))
                .put("/items/:id", exchange -> exchange.response().text("put"))
                .delete("/items/:id", exchange -> exchange.response().text("delete"))
                .build();

        assertEquals(Router.Match.Kind.NOT_FOUND, router.find("GET", "/missing").kind());
        assertEquals(Router.Match.Kind.NOT_FOUND, router.find("POST", "/health/extra").kind());

        Router.Match health = router.find("POST", "/health");
        assertEquals(Router.Match.Kind.METHOD_NOT_ALLOWED, health.kind());
        assertEquals("GET", health.allow());

        Router.Match item = router.find("GET", "/items/3");
        assertEquals(Router.Match.Kind.METHOD_NOT_ALLOWED, item.kind());
        assertEquals("DELETE, PUT", item.allow());

        HttpResponse response = dispatch(router, "GET", "/items/3");
        assertEquals(405, response.status());
        assertEquals("DELETE, PUT", response.header("Allow"));
        assertEquals("method not allowed", new String(response.body(), java.nio.charset.StandardCharsets.UTF_8));
    }

    @Test
    void staticPrefixDoesNotSwallowAMoreSpecificRoute(@TempDir Path dir) throws Exception {
        Path root = Files.createDirectories(dir.resolve("www"));
        Files.writeString(root.resolve("hello.txt"), "file");
        AtomicReference<String> seen = new AtomicReference<>();
        Router router = Router.builder()
                .files("/static", root)
                .get("/static/special", exchange -> seen.set("route"))
                .build();

        dispatch(router, "GET", "/static/special");
        assertEquals("route", seen.get());

        HttpResponse file = dispatch(router, "GET", "/static/hello.txt");
        assertEquals(200, file.status());
        assertEquals("file", new String(file.body(), java.nio.charset.StandardCharsets.UTF_8));

        HttpResponse missing = dispatch(router, "POST", "/static/hello.txt");
        assertEquals(405, missing.status());
        assertEquals("GET", missing.header("Allow"));
    }

    @Test
    void rejectsBadPatterns() {
        Router.Builder builder = Router.builder();
        assertThrows(IllegalArgumentException.class, () -> builder.get("users/:id", exchange -> { }));
        assertThrows(IllegalArgumentException.class, () -> builder.route("get", "/users", exchange -> { }));
        assertThrows(IllegalArgumentException.class, () -> builder.get("/users/:id/:id", exchange -> { }));
        assertThrows(IllegalArgumentException.class, () -> builder.files("/", temp));
        assertThrows(IllegalArgumentException.class, () -> builder.files("/../etc", temp));
    }

    private static HttpResponse dispatch(Router router, String method, String path) {
        HttpRequest request = new RequestParser(8192, 32 * 1024, 1024)
                .parse(bytes(method + " " + path + " HTTP/1.1\r\nHost: localhost\r\n\r\n"),
                        (method + " " + path + " HTTP/1.1\r\nHost: localhost\r\n\r\n").length())
                .request();
        HttpResponse response = new HttpResponse();
        try {
            router.dispatch(new Exchange(request, response));
        } catch (Exception ex) {
            throw new AssertionError(ex);
        }
        return response;
    }

    private static byte[] bytes(String raw) {
        return raw.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
    }
}
