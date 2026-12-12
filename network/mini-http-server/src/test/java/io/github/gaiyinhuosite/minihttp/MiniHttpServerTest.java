package io.github.gaiyinhuosite.minihttp;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

@Timeout(value = 20, unit = TimeUnit.SECONDS)
class MiniHttpServerTest {

    @TempDir
    Path temp;

    private final List<MiniHttpServer> servers = new ArrayList<>();
    private final List<Socket> sockets = new ArrayList<>();
    private final List<ExecutorService> pools = new ArrayList<>();
    private HttpClientHolder client;
    private Path www;

    @BeforeEach
    void setUp() throws IOException {
        www = Files.createDirectories(temp.resolve("www"));
        client = HttpClientHolder.create();
    }

    @AfterEach
    void tearDown() {
        for (Socket socket : sockets) {
            try {
                socket.close();
            } catch (IOException ignored) {
                // already closed
            }
        }
        for (ExecutorService pool : pools) {
            pool.shutdownNow();
        }
        for (MiniHttpServer server : servers) {
            server.close();
        }
    }

    @Test
    void ephemeralPortServesGetWithKeepAliveFraming() throws Exception {
        MiniHttpServer server = start();
        assertTrue(server.port() > 0);

        RawClient raw = open(server.port());
        RawResponse response = raw.send(request("GET /health HTTP/1.1", "Host: localhost"));
        assertEquals("HTTP/1.1 200 OK", response.statusLine);
        assertEquals(200, response.status);
        assertEquals("ok", response.bodyText());
        assertEquals("2", response.header("content-length"));
        assertEquals("keep-alive", response.header("connection"));
        assertEquals("text/plain; charset=utf-8", response.header("content-type"));
        assertTrue(response.header("x-response-time").matches("\\d+ms"));
        assertTrue(response.rawHead.contains("\r\n"));

        Reply query = get(server, "/health?ready=1");
        assertEquals(200, query.status);
        assertEquals("ok", query.body);
    }

    @Test
    void routesMethodsPathParamsAndQuery() throws Exception {
        MiniHttpServer server = start();
        assertEquals("special", get(server, "/users/me").body);
        assertEquals("user=42", get(server, "/users/42").body);
        assertEquals("user=a b", get(server, "/users/a%20b").body);
        assertEquals("java", get(server, "/search?q=java").body);
        assertEquals("a b", get(server, "/search?q=a+b").body);
        assertEquals("a,b", get(server, "/tags?tag=a&tag=b").body);

        Reply created = send(server, "PUT", "/items/9", "text/plain", "ignored".getBytes(StandardCharsets.UTF_8));
        assertEquals(200, created.status);
        assertEquals("put 9", created.body);
        assertEquals("deleted 9", send(server, "DELETE", "/items/9", null, null).body);

        byte[] payload = new byte[] {0, 1, 2, (byte) 0xFF};
        Reply echo = send(server, "POST", "/echo", "application/octet-stream", payload);
        assertEquals(200, echo.status);
        assertArrayEquals(payload, echo.bytes);

        Reply empty = send(server, "POST", "/echo", null, new byte[0]);
        assertEquals(200, empty.status);
        assertEquals(0, empty.bytes.length);

        RawClient raw = open(server.port());
        RawResponse utf8 = raw.send(request("GET /utf8 HTTP/1.1", "Host: localhost", "Connection: close"));
        assertEquals(200, utf8.status);
        assertEquals("6", utf8.header("content-length"));
        assertArrayEquals("你好".getBytes(StandardCharsets.UTF_8), utf8.body);
    }

    @Test
    void notFoundMethodNotAllowedAndException() throws Exception {
        MiniHttpServer server = start();
        Reply missing = get(server, "/missing");
        assertEquals(404, missing.status);
        assertEquals("not found", missing.body);

        Reply denied = get(server, "/only");
        assertEquals(405, denied.status);
        assertEquals("method not allowed", denied.body);
        assertEquals("POST", denied.header("allow"));

        Reply boom = get(server, "/boom");
        assertEquals(500, boom.status);
        assertEquals("internal server error", boom.body);
        assertFalse(boom.body.contains("secret"));
        assertTrue(boom.header("x-response-time").matches("\\d+ms"));
    }

    @Test
    void loggingMiddlewareObservesTheFinalStatus() throws Exception {
        List<String> lines = new ArrayList<>();
        MiniHttpServer server = start(
                ServerConfig.builder().build(),
                app(www),
                List.of(Middlewares.logging(lines::add), Middlewares.exceptions(), Middlewares.timing()));
        assertEquals(500, get(server, "/boom").status);
        assertEquals(1, lines.size());
        assertTrue(lines.get(0).startsWith("GET /boom 500 "));
    }

    @Test
    void staticFilesMimeAndPathTraversal() throws Exception {
        Files.writeString(www.resolve("hello.txt"), "hello-static");
        Files.writeString(www.resolve("index.html"), "home");
        Files.write(www.resolve("pixel.png"), new byte[] {1, 2, 3, 4});
        Files.writeString(temp.resolve("secret.txt"), "SECRET");
        MiniHttpServer server = start();

        Reply file = get(server, "/static/hello.txt");
        assertEquals(200, file.status);
        assertEquals("hello-static", file.body);
        assertEquals("text/plain; charset=utf-8", file.header("content-type"));

        Reply index = get(server, "/static/");
        assertEquals(200, index.status);
        assertEquals("home", index.body);
        assertEquals("text/html; charset=utf-8", index.header("content-type"));

        Reply png = get(server, "/static/pixel.png");
        assertEquals(200, png.status);
        assertArrayEquals(new byte[] {1, 2, 3, 4}, png.bytes);
        assertEquals("image/png", png.header("content-type"));

        assertEquals(404, get(server, "/static/missing.txt").status);
        Reply postFile = send(server, "POST", "/static/hello.txt", null, new byte[0]);
        assertEquals(405, postFile.status);
        assertEquals("GET", postFile.header("allow"));

        RawClient raw = open(server.port());
        RawResponse dots = raw.send(request(
                "GET /static/../secret.txt HTTP/1.1",
                "Host: localhost",
                "Connection: close"));
        assertEquals(403, dots.status);
        assertFalse(dots.bodyText().contains("SECRET"));

        RawClient encoded = open(server.port());
        RawResponse escaped = encoded.send(request(
                "GET /static/%2e%2e/secret.txt HTTP/1.1",
                "Host: localhost",
                "Connection: close"));
        assertEquals(403, escaped.status);
        assertFalse(escaped.bodyText().contains("SECRET"));

        RawClient slash = open(server.port());
        RawResponse encodedSlash = slash.send(request(
                "GET /static/%2e%2e%2fsecret.txt HTTP/1.1",
                "Host: localhost",
                "Connection: close"));
        assertEquals(400, encodedSlash.status);
        assertFalse(encodedSlash.bodyText().contains("SECRET"));
    }

    @Test
    void malformedRequestsCloseTheConnection() throws Exception {
        MiniHttpServer server = start();
        assertClosedError(server, 400, request("GET /health HTTP/1.1"));
        assertClosedError(server, 400, request(
                "GET /health HTTP/1.1",
                "Host: localhost",
                "Content-Length: nope"));
        assertClosedError(server, 400, bytes("GET /health HTTP/1.1\nHost: localhost\n\n"));
        assertClosedError(server, 505, request("GET /health HTTP/2.0", "Host: localhost"));
        assertClosedError(server, 501, request(
                "POST /echo HTTP/1.1",
                "Host: localhost",
                "Transfer-Encoding: chunked"));
    }

    @Test
    void headerAndBodyLimits() throws Exception {
        MiniHttpServer server = start(
                ServerConfig.builder().maxRequestLineBytes(64).maxHeaderBytes(96).maxBodyBytes(4).build(),
                app(www),
                List.of(Middlewares.exceptions()));
        String pad = "a".repeat(80);
        assertClosedError(server, 431, request("GET /health HTTP/1.1", "Host: localhost", "X-Pad: " + pad));
        assertClosedError(server, 413, request(
                "POST /echo HTTP/1.1",
                "Host: localhost",
                "Content-Length: 8"));
    }

    @Test
    void sequentialReuseAndPipelining() throws Exception {
        MiniHttpServer server = start();
        RawClient raw = open(server.port());
        for (int i = 0; i < 3; i++) {
            RawResponse response = raw.send(request("GET /health HTTP/1.1", "Host: localhost"));
            assertEquals(200, response.status);
            assertEquals("ok", response.bodyText());
            assertEquals("keep-alive", response.header("connection"));
        }

        byte[] post = request("POST /echo HTTP/1.1", "Host: localhost");
        byte[] get = request("GET /users/5 HTTP/1.1", "Host: localhost");
        byte[] both = new byte[post.length + get.length];
        System.arraycopy(post, 0, both, 0, post.length);
        System.arraycopy(get, 0, both, post.length, get.length);
        raw.out.write(both);
        raw.out.flush();
        RawResponse echoed = readResponse(raw.in);
        RawResponse user = readResponse(raw.in);
        assertEquals(200, echoed.status);
        assertEquals(0, echoed.body.length);
        assertEquals(200, user.status);
        assertEquals("user=5", user.bodyText());
    }

    @Test
    void http10AndConnectionClose() throws Exception {
        MiniHttpServer server = start();
        RawClient old = open(server.port());
        RawResponse closed = old.send(bytes("GET /health HTTP/1.0\r\n\r\n"));
        assertEquals("HTTP/1.0 200 OK", closed.statusLine);
        assertEquals("close", closed.header("connection"));
        assertEquals("ok", closed.bodyText());
        assertEquals(-1, old.in.read());

        RawClient kept = open(server.port());
        RawResponse first = kept.send(bytes("GET /health HTTP/1.0\r\nConnection: keep-alive\r\n\r\n"));
        assertEquals(200, first.status);
        assertEquals("keep-alive", first.header("connection"));
        RawResponse second = kept.send(bytes("GET /health HTTP/1.0\r\nConnection: keep-alive\r\n\r\n"));
        assertEquals("ok", second.bodyText());

        RawClient once = open(server.port());
        RawResponse done = once.send(request(
                "GET /health HTTP/1.1",
                "Host: localhost",
                "Connection: close"));
        assertEquals("close", done.header("connection"));
        assertEquals(-1, once.in.read());
    }

    @Test
    void concurrentRequestsDoNotMixPathParams() throws Exception {
        MiniHttpServer server = start();
        ExecutorService pool = Executors.newFixedThreadPool(8);
        pools.add(pool);
        List<Future<String>> futures = new ArrayList<>();
        for (int i = 0; i < 32; i++) {
            int id = i;
            futures.add(pool.submit(() -> get(server, "/users/" + id).body));
        }
        for (int i = 0; i < futures.size(); i++) {
            assertEquals("user=" + i, futures.get(i).get(5, TimeUnit.SECONDS));
        }
    }

    @Test
    void shutdownIsIdempotentAndRejectsNewConnections() throws Exception {
        MiniHttpServer server = start();
        int port = server.port();
        assertEquals(200, get(server, "/health").status);
        long started = System.nanoTime();
        server.close();
        server.close();
        long millis = (System.nanoTime() - started) / 1_000_000L;
        assertTrue(millis < 2000L, "close took " + millis + "ms");
        try (Socket socket = new Socket()) {
            assertThrows(IOException.class,
                    () -> socket.connect(new InetSocketAddress("127.0.0.1", port), 500));
        }
    }

    private MiniHttpServer start() throws IOException {
        return start(
                ServerConfig.builder().build(),
                app(www),
                List.of(Middlewares.exceptions(), Middlewares.timing()));
    }

    private MiniHttpServer start(ServerConfig config, Router router, List<Middleware> middleware) throws IOException {
        MiniHttpServer server = MiniHttpServer.start(config, router, middleware);
        servers.add(server);
        return server;
    }

    private static Router app(Path root) {
        return Router.builder()
                .get("/health", exchange -> exchange.response().text("ok"))
                .get("/users/:id", exchange -> exchange.response().text("user=" + exchange.pathParam("id")))
                .get("/users/me", exchange -> exchange.response().text("special"))
                .get("/search", exchange -> {
                    String query = exchange.queryParam("q");
                    exchange.response().text(query == null ? "" : query);
                })
                .get("/tags", exchange -> exchange.response().text(
                        String.join(",", exchange.request().queryParams("tag"))))
                .get("/utf8", exchange -> exchange.response().text("你好"))
                .post("/echo", exchange -> {
                    String type = exchange.request().header("content-type");
                    exchange.response().body(exchange.request().body());
                    if (type != null) {
                        exchange.response().contentType(type);
                    }
                })
                .put("/items/:id", exchange -> exchange.response().text("put " + exchange.pathParam("id")))
                .delete("/items/:id", exchange -> exchange.response().text("deleted " + exchange.pathParam("id")))
                .post("/only", exchange -> exchange.response().text("posted"))
                .get("/boom", exchange -> {
                    throw new IllegalStateException("secret-token");
                })
                .files("/static", root)
                .build();
    }

    private Reply get(MiniHttpServer server, String path) throws Exception {
        return send(server, "GET", path, null, null);
    }

    private Reply send(MiniHttpServer server, String method, String path, String contentType, byte[] body)
            throws Exception {
        java.net.http.HttpRequest.Builder builder = java.net.http.HttpRequest
                .newBuilder(URI.create("http://127.0.0.1:" + server.port() + path))
                .timeout(Duration.ofSeconds(3));
        if (contentType != null) {
            builder.header("Content-Type", contentType);
        }
        java.net.http.HttpRequest request = switch (method) {
            case "GET" -> builder.GET().build();
            case "DELETE" -> builder.DELETE().build();
            case "PUT" -> builder.PUT(java.net.http.HttpRequest.BodyPublishers.ofByteArray(body)).build();
            case "POST" -> builder.POST(java.net.http.HttpRequest.BodyPublishers.ofByteArray(
                    body == null ? new byte[0] : body)).build();
            default -> throw new IllegalArgumentException(method);
        };
        java.net.http.HttpResponse<byte[]> response = client.send(
                request, java.net.http.HttpResponse.BodyHandlers.ofByteArray());
        return new Reply(response.statusCode(), response.body(), response.headers());
    }

    private void assertClosedError(MiniHttpServer server, int status, byte[] raw) throws IOException {
        RawClient clientSocket = open(server.port());
        RawResponse response = clientSocket.send(raw);
        assertEquals(status, response.status, response.bodyText());
        assertEquals("close", response.header("connection"));
        assertEquals(-1, clientSocket.in.read());
    }

    private RawClient open(int port) throws IOException {
        Socket socket = new Socket();
        sockets.add(socket);
        socket.setTcpNoDelay(true);
        socket.connect(new InetSocketAddress("127.0.0.1", port), 2000);
        socket.setSoTimeout(3000);
        return new RawClient(socket);
    }

    private static byte[] request(String... lines) {
        return (String.join("\r\n", lines) + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII);
    }

    private static byte[] bytes(String raw) {
        return raw.getBytes(StandardCharsets.US_ASCII);
    }

    private static RawResponse readResponse(InputStream in) throws IOException {
        ByteArrayOutputStream headerBytes = new ByteArrayOutputStream();
        int matched = 0;
        while (matched < 4) {
            int value = in.read();
            if (value < 0) {
                throw new EOFException("eof before headers");
            }
            headerBytes.write(value);
            if (headerBytes.size() > 64 * 1024) {
                throw new IOException("response headers too large");
            }
            byte expect = "\r\n\r\n".getBytes(StandardCharsets.US_ASCII)[matched];
            if (value == (expect & 0xFF)) {
                matched++;
            } else {
                matched = value == '\r' ? 1 : 0;
            }
        }
        String headerText = headerBytes.toString(StandardCharsets.ISO_8859_1);
        String block = headerText.substring(0, headerText.length() - 4);
        String[] lines = block.split("\r\n", -1);
        String statusLine = lines[0];
        String[] parts = statusLine.split(" ", 3);
        int status = Integer.parseInt(parts[1]);
        Map<String, String> headers = new LinkedHashMap<>();
        for (int i = 1; i < lines.length; i++) {
            if (lines[i].isEmpty()) {
                continue;
            }
            int colon = lines[i].indexOf(':');
            if (colon <= 0) {
                throw new IOException("bad response header");
            }
            headers.put(lines[i].substring(0, colon).trim().toLowerCase(Locale.ROOT),
                    lines[i].substring(colon + 1).trim());
        }
        String lengthText = headers.get("content-length");
        if (lengthText == null) {
            throw new IOException("missing content-length");
        }
        int length = Integer.parseInt(lengthText);
        byte[] responseBody = in.readNBytes(length);
        if (responseBody.length != length) {
            throw new EOFException("short body");
        }
        return new RawResponse(statusLine, status, headers, responseBody, headerText);
    }

    private static final class Reply {
        private final int status;
        private final byte[] bytes;
        private final String body;
        private final java.net.http.HttpHeaders headers;

        private Reply(int status, byte[] bytes, java.net.http.HttpHeaders headers) {
            this.status = status;
            this.bytes = bytes;
            this.body = new String(bytes, StandardCharsets.UTF_8);
            this.headers = headers;
        }

        private String header(String name) {
            return headers.firstValue(name).orElse(null);
        }
    }

    private static final class RawClient {
        private final OutputStream out;
        private final InputStream in;

        private RawClient(Socket socket) throws IOException {
            this.out = socket.getOutputStream();
            this.in = new BufferedInputStream(socket.getInputStream());
        }

        private RawResponse send(byte[] payload) throws IOException {
            out.write(payload);
            out.flush();
            return readResponse(in);
        }
    }

    private static final class RawResponse {
        private final String statusLine;
        private final int status;
        private final Map<String, String> headers;
        private final byte[] body;
        private final String rawHead;

        private RawResponse(
                String statusLine,
                int status,
                Map<String, String> headers,
                byte[] body,
                String rawHead) {
            this.statusLine = statusLine;
            this.status = status;
            this.headers = headers;
            this.body = body;
            this.rawHead = rawHead;
        }

        private String header(String name) {
            return headers.get(name.toLowerCase(Locale.ROOT));
        }

        private String bodyText() {
            return new String(body, StandardCharsets.UTF_8);
        }
    }

    /** Hides {@code java.net.http.HttpClient} so the test stays readable next to our own types. */
    private static final class HttpClientHolder {
        private final java.net.http.HttpClient delegate;

        private HttpClientHolder(java.net.http.HttpClient delegate) {
            this.delegate = delegate;
        }

        private static HttpClientHolder create() {
            return new HttpClientHolder(java.net.http.HttpClient.newBuilder()
                    .version(java.net.http.HttpClient.Version.HTTP_1_1)
                    .followRedirects(java.net.http.HttpClient.Redirect.NEVER)
                    .connectTimeout(Duration.ofSeconds(2))
                    .build());
        }

        private java.net.http.HttpResponse<byte[]> send(
                java.net.http.HttpRequest request,
                java.net.http.HttpResponse.BodyHandler<byte[]> handler) throws Exception {
            return delegate.send(request, handler);
        }
    }
}
