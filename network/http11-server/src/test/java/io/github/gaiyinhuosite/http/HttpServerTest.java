package io.github.gaiyinhuosite.http;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

@Timeout(value = 15, unit = TimeUnit.SECONDS)
class HttpServerTest {

    private final List<HttpServer> servers = new ArrayList<>();
    private final List<Socket> sockets = new ArrayList<>();
    private final List<ExecutorService> pools = new ArrayList<>();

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
        for (HttpServer server : servers) {
            server.close();
        }
    }

    @Test
    void getHealthReturnsOk() throws Exception {
        HttpServer server = start(config());
        RawResponse response = exchange(server.port(), request(
                "GET /health HTTP/1.1",
                "Host: localhost",
                "Connection: close"));
        assertEquals("HTTP/1.1 200 OK", response.statusLine);
        assertEquals(200, response.status);
        assertEquals("2", response.header("content-length"));
        assertEquals("close", response.header("connection"));
        assertArrayEquals("ok".getBytes(StandardCharsets.UTF_8), response.body);
    }

    @Test
    void queryStringIsNotPartOfThePath() throws Exception {
        HttpServer server = start(config());
        RawResponse response = exchange(server.port(), request(
                "GET /health?ready=1 HTTP/1.1",
                "Host: localhost",
                "Connection: close"));
        assertEquals(200, response.status);
        assertArrayEquals("ok".getBytes(StandardCharsets.UTF_8), response.body);
    }

    @Test
    void postEchoReturnsTheRawBody() throws Exception {
        HttpServer server = start(config());
        byte[] body = new byte[] {0, 1, (byte) 255, 'A'};
        RawResponse response = exchange(server.port(), withBody(request(
                "POST /echo HTTP/1.1",
                "Host: localhost",
                "Content-Type: application/octet-stream",
                "Content-Length: " + body.length,
                "Connection: close"), body));
        assertEquals(200, response.status);
        assertEquals("application/octet-stream", response.header("content-type"));
        assertArrayEquals(body, response.body);
    }

    @Test
    void headerNamesAreCaseInsensitive() throws Exception {
        HttpServer server = start(config());
        RawResponse response = exchange(server.port(), withBody(request(
                "POST /echo HTTP/1.1",
                "hOsT: localhost",
                "cOnTeNt-TyPe: text/plain",
                "cOnTeNt-LeNgTh: 4",
                "CoNnEcTiOn: close"), "ping".getBytes(StandardCharsets.US_ASCII)));
        assertEquals(200, response.status);
        assertEquals("text/plain", response.header("content-type"));
        assertArrayEquals("ping".getBytes(StandardCharsets.US_ASCII), response.body);
        assertEquals(-1, response.trailing);
    }

    @Test
    void missingContentLengthMeansNoBody() throws Exception {
        HttpServer server = start(config());
        RawResponse response = exchange(server.port(), request(
                "POST /echo HTTP/1.1",
                "Host: localhost",
                "Connection: close"));
        assertEquals(200, response.status);
        assertEquals(0, response.body.length);
    }

    @Test
    void unknownPathIs404() throws Exception {
        HttpServer server = start(config());
        RawResponse response = exchange(server.port(), request(
                "GET /missing HTTP/1.1",
                "Host: localhost",
                "Connection: close"));
        assertEquals(404, response.status);
        assertNull(response.header("allow"));
        assertArrayEquals("not found".getBytes(StandardCharsets.US_ASCII), response.body);
    }

    @Test
    void wrongMethodIs405WithAllow() throws Exception {
        HttpServer server = start(config());
        RawResponse echo = exchange(server.port(), request(
                "GET /echo HTTP/1.1",
                "Host: localhost",
                "Connection: close"));
        assertEquals("HTTP/1.1 405 Method Not Allowed", echo.statusLine);
        assertEquals("POST", echo.header("allow"));
        RawResponse health = exchange(server.port(), request(
                "POST /health HTTP/1.1",
                "Host: localhost",
                "Content-Length: 0",
                "Connection: close"));
        assertEquals(405, health.status);
        assertEquals("GET", health.header("allow"));
    }

    @Test
    void requestLineTooLongIs400AndCloses() throws Exception {
        HttpServer server = start(config().maxRequestLineBytes(32));
        String path = "/" + "a".repeat(40);
        RawResponse response = exchange(server.port(), request(
                "GET " + path + " HTTP/1.1",
                "Host: localhost",
                "Connection: close"));
        assertEquals(400, response.status);
        assertEquals("close", response.header("connection"));
        assertEquals(-1, response.trailing);
    }

    @Test
    void headerLineTooLongIs431AndCloses() throws Exception {
        HttpServer server = start(config().maxHeaderLineBytes(48).maxHeaderBytes(8192));
        RawResponse response = exchange(server.port(), request(
                "GET /health HTTP/1.1",
                "Host: localhost",
                "X-Big: " + "a".repeat(80),
                "Connection: close"));
        assertEquals(431, response.status);
        assertEquals("close", response.header("connection"));
        assertEquals(-1, response.trailing);
    }

    @Test
    void headerSectionTooLargeIs431AndCloses() throws Exception {
        HttpServer server = start(config().maxHeaderLineBytes(200).maxHeaderBytes(80));
        String pad = "X-Pad: " + "a".repeat(40);
        RawResponse response = exchange(server.port(), request(
                "GET /health HTTP/1.1",
                "Host: localhost",
                pad,
                pad,
                "Connection: close"));
        assertEquals(431, response.status);
        assertEquals(-1, response.trailing);
    }

    @Test
    void bodyTooLargeIs413AndCloses() throws Exception {
        HttpServer server = start(config().maxBodyBytes(8));
        RawResponse response = exchange(server.port(), request(
                "POST /echo HTTP/1.1",
                "Host: localhost",
                "Content-Length: 1000000",
                "Connection: close"));
        assertEquals(413, response.status);
        assertEquals("close", response.header("connection"));
        assertEquals(-1, response.trailing);
    }

    @Test
    void chunkedIs501AndCloses() throws Exception {
        HttpServer server = start(config());
        RawResponse response = exchange(server.port(), request(
                "POST /echo HTTP/1.1",
                "Host: localhost",
                "Transfer-Encoding: chunked",
                "Connection: close"));
        assertEquals(501, response.status);
        assertEquals("chunked not supported", new String(response.body, StandardCharsets.US_ASCII));
        assertEquals("close", response.header("connection"));
        assertEquals(-1, response.trailing);
    }

    @Test
    void http11WithoutHostIs400() throws Exception {
        HttpServer server = start(config());
        RawResponse response = exchange(server.port(), request(
                "GET /health HTTP/1.1",
                "Connection: close"));
        assertEquals(400, response.status);
        assertEquals(-1, response.trailing);
    }

    @Test
    void http10ClosesUnlessKeepAliveIsAskedFor() throws Exception {
        HttpServer server = start(config());
        RawResponse response = exchange(server.port(), request("GET /health HTTP/1.0"));
        assertEquals("HTTP/1.0 200 OK", response.statusLine);
        assertEquals("close", response.header("connection"));
        assertEquals(-1, response.trailing);
    }

    @Test
    void unsupportedVersionIs505() throws Exception {
        HttpServer server = start(config());
        RawResponse response = exchange(server.port(), request(
                "GET /health HTTP/1.2",
                "Host: localhost",
                "Connection: close"));
        assertEquals(505, response.status);
        assertEquals(-1, response.trailing);
    }

    @Test
    void keepAliveServesTwoPipelinedRequests() throws Exception {
        HttpServer server = start(config());
        byte[] first = request("GET /health HTTP/1.1", "Host: localhost");
        byte[] second = withBody(request(
                "POST /echo HTTP/1.1",
                "Host: localhost",
                "Content-Length: 4"), "pong".getBytes(StandardCharsets.US_ASCII));
        try (Socket socket = connect(server.port())) {
            socket.getOutputStream().write(concat(first, second));
            socket.getOutputStream().flush();
            InputStream in = socket.getInputStream();
            RawResponse health = readResponse(in, false);
            RawResponse echo = readResponse(in, false);
            assertEquals(200, health.status);
            assertEquals("keep-alive", health.header("connection"));
            assertArrayEquals("ok".getBytes(StandardCharsets.US_ASCII), health.body);
            assertEquals(200, echo.status);
            assertEquals("keep-alive", echo.header("connection"));
            assertArrayEquals("pong".getBytes(StandardCharsets.US_ASCII), echo.body);
            socket.setSoTimeout(300);
            assertThrows(java.net.SocketTimeoutException.class, in::read);
        }
    }

    @Test
    void connectionCloseDropsTheSocket() throws Exception {
        HttpServer server = start(config());
        RawResponse response = exchange(server.port(), request(
                "GET /health HTTP/1.1",
                "Host: localhost",
                "Connection: close"));
        assertEquals(200, response.status);
        assertEquals("close", response.header("connection"));
        assertEquals(-1, response.trailing);
    }

    @Test
    void idleConnectionCloses() throws Exception {
        HttpServer server = start(config().idleTimeout(Duration.ofMillis(400)));
        try (Socket socket = connect(server.port())) {
            socket.getOutputStream().write(request("GET /health HTTP/1.1", "Host: localhost"));
            socket.getOutputStream().flush();
            RawResponse response = readResponse(socket.getInputStream(), false);
            assertEquals(200, response.status);
            assertEquals("keep-alive", response.header("connection"));
            assertEquals(-1, socket.getInputStream().read());
        }
    }

    @Test
    void concurrentClientsGetTheirOwnBodies() throws Exception {
        int clients = 8;
        HttpServer server = start(config().workerThreads(4).queueCapacity(32));
        ExecutorService pool = Executors.newFixedThreadPool(clients);
        pools.add(pool);
        List<Future<RawResponse>> futures = new ArrayList<>();
        for (int i = 0; i < clients; i++) {
            byte[] body = new byte[] {(byte) i, (byte) (255 - i)};
            byte[] message = withBody(request(
                    "POST /echo HTTP/1.1",
                    "Host: localhost",
                    "Content-Length: 2",
                    "Connection: close"), body);
            int port = server.port();
            futures.add(pool.submit(() -> exchange(port, message)));
        }
        for (int i = 0; i < clients; i++) {
            RawResponse response = futures.get(i).get(5, TimeUnit.SECONDS);
            assertEquals(200, response.status);
            assertArrayEquals(new byte[] {(byte) i, (byte) (255 - i)}, response.body);
        }
    }

    @Test
    void fullQueueIsRejectedAndClosed() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Router router = Router.builder()
                .get("/hold", request -> {
                    entered.countDown();
                    release.await(5, TimeUnit.SECONDS);
                    return HttpResponse.text(200, "OK", "done");
                })
                .get("/health", request -> HttpResponse.text(200, "OK", "ok"))
                .build();
        HttpServer server = start(config().workerThreads(1).queueCapacity(1), router);
        try {
            Socket blocker = connect(server.port());
            blocker.getOutputStream().write(request(
                    "GET /hold HTTP/1.1",
                    "Host: localhost",
                    "Connection: close"));
            blocker.getOutputStream().flush();
            assertTrue(entered.await(2, TimeUnit.SECONDS));

            Socket queued = connect(server.port());
            queued.getOutputStream().write(request(
                    "GET /health HTTP/1.1",
                    "Host: localhost",
                    "Connection: close"));
            queued.getOutputStream().flush();
            awaitTrue(() -> server.queued() >= 1);

            // Rejected on accept, before this client writes. Read first so a later write cannot RST the 503.
            Socket rejected = connect(server.port());
            RawResponse denied = readResponse(rejected.getInputStream(), true);
            assertEquals(503, denied.status);
            assertEquals("close", denied.header("connection"));
            assertEquals("unavailable", new String(denied.body, StandardCharsets.US_ASCII));
            assertEquals(-1, denied.trailing);

            release.countDown();
            RawResponse held = readResponse(blocker.getInputStream(), true);
            RawResponse health = readResponse(queued.getInputStream(), true);
            assertEquals(200, held.status);
            assertArrayEquals("done".getBytes(StandardCharsets.US_ASCII), held.body);
            assertEquals(200, health.status);
            assertArrayEquals("ok".getBytes(StandardCharsets.US_ASCII), health.body);
        } finally {
            release.countDown();
        }
    }

    @Test
    void shutdownFinishesTheRequestInFlight() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Router router = Router.builder()
                .get("/hold", request -> {
                    entered.countDown();
                    if (!release.await(5, TimeUnit.SECONDS)) {
                        return HttpResponse.text(500, "Internal Server Error", "late");
                    }
                    return HttpResponse.text(200, "OK", "done");
                })
                .build();
        HttpServer server = start(config().workerThreads(2).queueCapacity(4).shutdownGrace(Duration.ofSeconds(3)), router);
        try {
            Socket socket = connect(server.port());
            socket.getOutputStream().write(request(
                    "GET /hold HTTP/1.1",
                    "Host: localhost",
                    "Connection: close"));
            socket.getOutputStream().flush();
            assertTrue(entered.await(2, TimeUnit.SECONDS));
            Thread closer = new Thread(server::close, "closer");
            closer.start();
            awaitTrue(server::isAwaitingGrace);
            release.countDown();
            RawResponse response = readResponse(socket.getInputStream(), true);
            assertEquals(200, response.status);
            assertArrayEquals("done".getBytes(StandardCharsets.US_ASCII), response.body);
            closer.join(3000);
            assertTrue(!closer.isAlive());
            assertThrows(IOException.class, () -> connect(server.port()));
        } finally {
            release.countDown();
        }
    }

    @Test
    void shutdownInterruptsAfterGrace() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        Router router = Router.builder()
                .get("/hold", request -> {
                    entered.countDown();
                    try {
                        Thread.sleep(10_000);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw e;
                    }
                    return HttpResponse.text(200, "OK", "done");
                })
                .build();
        HttpServer server = start(
                config().workerThreads(1).queueCapacity(1).shutdownGrace(Duration.ofMillis(200)),
                router);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        pools.add(pool);
        int port = server.port();
        Future<RawResponse> future = pool.submit(() -> exchange(port, request(
                "GET /hold HTTP/1.1",
                "Host: localhost",
                "Connection: close")));
        assertTrue(entered.await(2, TimeUnit.SECONDS));
        long start = System.nanoTime();
        server.close();
        long millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        assertTrue(millis < 2000, "close took " + millis + "ms");
        ExecutionException error = assertThrows(ExecutionException.class, () -> future.get(2, TimeUnit.SECONDS));
        assertTrue(error.getCause() instanceof IOException, String.valueOf(error.getCause()));
    }

    private HttpServer start(HttpServerConfig.Builder builder) throws IOException {
        return start(builder, Router.defaults());
    }

    private HttpServer start(HttpServerConfig.Builder builder, Router router) throws IOException {
        HttpServer server = HttpServer.start(builder.build(), router);
        servers.add(server);
        return server;
    }

    private static HttpServerConfig.Builder config() {
        return HttpServerConfig.builder()
                .host("127.0.0.1")
                .port(0)
                .workerThreads(4)
                .queueCapacity(16)
                .idleTimeout(Duration.ofSeconds(2))
                .requestTimeout(Duration.ofSeconds(2))
                .shutdownGrace(Duration.ofSeconds(2));
    }

    private RawResponse exchange(int port, byte[] message) throws IOException {
        try (Socket socket = connect(port)) {
            socket.getOutputStream().write(message);
            socket.getOutputStream().flush();
            return readResponse(socket.getInputStream(), true);
        }
    }

    private Socket connect(int port) throws IOException {
        Socket socket = new Socket();
        sockets.add(socket);
        socket.connect(new InetSocketAddress("127.0.0.1", port), 1000);
        socket.setTcpNoDelay(true);
        socket.setSoTimeout(2000);
        return socket;
    }

    private static void awaitTrue(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (System.nanoTime() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            Thread.sleep(10);
        }
        fail("condition not met");
    }

    private static byte[] request(String... lines) {
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) {
                builder.append("\r\n");
            }
            builder.append(lines[i]);
        }
        builder.append("\r\n\r\n");
        return builder.toString().getBytes(StandardCharsets.US_ASCII);
    }

    private static byte[] withBody(byte[] head, byte[] body) {
        return concat(head, body);
    }

    private static byte[] concat(byte[]... parts) {
        int size = 0;
        for (byte[] part : parts) {
            size += part.length;
        }
        byte[] out = new byte[size];
        int offset = 0;
        for (byte[] part : parts) {
            System.arraycopy(part, 0, out, offset, part.length);
            offset += part.length;
        }
        return out;
    }

    private static RawResponse readResponse(InputStream in, boolean readTrailing) throws IOException {
        ByteArrayOutputStream raw = new ByteArrayOutputStream();
        int matched = 0;
        byte[] end = {'\r', '\n', '\r', '\n'};
        while (matched < end.length) {
            int b = in.read();
            if (b < 0) {
                throw new EOFException("eof before headers ended");
            }
            raw.write(b);
            if (b == end[matched]) {
                matched++;
            } else if (b == '\r') {
                matched = 1;
            } else {
                matched = 0;
            }
            if (raw.size() > 65536) {
                throw new IOException("response header too large");
            }
        }
        byte[] headerBytes = raw.toByteArray();
        for (int i = 0; i < headerBytes.length; i++) {
            if (headerBytes[i] == '\n' && (i == 0 || headerBytes[i - 1] != '\r')) {
                throw new IOException("bare lf in header");
            }
        }
        String text = new String(headerBytes, StandardCharsets.ISO_8859_1);
        String block = text.substring(0, text.length() - 4);
        String[] lines = block.split("\r\n", -1);
        String statusLine = lines[0];
        int first = statusLine.indexOf(' ');
        int second = statusLine.indexOf(' ', first + 1);
        if (first <= 0 || second <= first + 1) {
            throw new IOException("bad status line");
        }
        int status = Integer.parseInt(statusLine.substring(first + 1, second));
        Map<String, String> headers = new LinkedHashMap<>();
        for (int i = 1; i < lines.length; i++) {
            String line = lines[i];
            int colon = line.indexOf(':');
            if (colon <= 0) {
                throw new IOException("bad header");
            }
            String name = line.substring(0, colon).trim().toLowerCase(Locale.ROOT);
            String value = line.substring(colon + 1).trim();
            headers.merge(name, value, (left, right) -> left + ", " + right);
        }
        String lengthText = headers.get("content-length");
        if (lengthText == null) {
            throw new IOException("missing content-length");
        }
        int length = Integer.parseInt(lengthText);
        byte[] body = in.readNBytes(length);
        if (body.length != length) {
            throw new EOFException("short body");
        }
        int trailing = -2;
        if (readTrailing) {
            trailing = in.read();
        }
        return new RawResponse(statusLine, status, headers, body, trailing);
    }

    private static final class RawResponse {
        private final String statusLine;
        private final int status;
        private final Map<String, String> headers;
        private final byte[] body;
        private final int trailing;

        private RawResponse(String statusLine, int status, Map<String, String> headers, byte[] body, int trailing) {
            this.statusLine = statusLine;
            this.status = status;
            this.headers = headers;
            this.body = body;
            this.trailing = trailing;
        }

        private String header(String name) {
            return headers.get(name);
        }
    }
}
