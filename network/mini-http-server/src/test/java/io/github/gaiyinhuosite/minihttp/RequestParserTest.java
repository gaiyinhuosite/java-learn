package io.github.gaiyinhuosite.minihttp;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

@Timeout(5)
class RequestParserTest {

    private final RequestParser parser = new RequestParser(8192, 32 * 1024, 1024);

    @Test
    void parsesMethodPathQueryHeadersAndBody() {
        byte[] message = bytes(
                "POST /users/a%20b?q=a+b&q=c%20d&flag HTTP/1.1\r\n"
                        + "Host: localhost\r\n"
                        + "Content-Length: 5\r\n"
                        + "X-Trace: one\r\n"
                        + "\r\n"
                        + "hello");
        RequestParser.Result result = parser.parse(message, message.length);
        assertTrue(result.ok());
        HttpRequest request = result.request();
        assertEquals("POST", request.method());
        assertEquals("/users/a b", request.path());
        assertEquals("q=a+b&q=c%20d&flag", request.query());
        assertEquals("a b", request.queryParam("q"));
        assertEquals(java.util.List.of("a b", "c d"), request.queryParams("q"));
        assertEquals("", request.queryParam("flag"));
        assertEquals("localhost", request.header("HOST"));
        assertEquals("one", request.header("x-trace"));
        assertArrayEquals("hello".getBytes(StandardCharsets.US_ASCII), request.body());
        assertEquals("HTTP/1.1", request.version());
        assertTrue(request.keepAlive());
        assertEquals(message.length, result.consumed());
    }

    @Test
    void stripsTrailingSlashAndIgnoresQueryInThePath() {
        RequestParser.Result result = parse("GET /health/?ready=1 HTTP/1.1\r\nHost: localhost\r\n\r\n");
        assertTrue(result.ok());
        assertEquals("/health", result.request().path());
        assertEquals("1", result.request().queryParam("ready"));
    }

    @Test
    void incompleteHeadersAndBodyAskForMore() {
        byte[] headers = bytes("POST /echo HTTP/1.1\r\nHost: localhost\r\nContent-Length: 5\r\n\r\n");
        byte[] partial = Arrays.copyOf(headers, headers.length + 2);
        System.arraycopy("hi".getBytes(StandardCharsets.US_ASCII), 0, partial, headers.length, 2);
        assertTrue(parser.parse(partial, partial.length).needsMore());

        byte[] full = Arrays.copyOf(headers, headers.length + 5);
        System.arraycopy("hello".getBytes(StandardCharsets.US_ASCII), 0, full, headers.length, 5);
        full = concat(full, bytes("G"));
        RequestParser.Result result = parser.parse(full, full.length);
        assertTrue(result.ok());
        assertArrayEquals("hello".getBytes(StandardCharsets.US_ASCII), result.request().body());
        assertEquals(full.length - 1, result.consumed());
        byte[] incomplete = bytes("GET /health HTTP/1.1\r\nHost: localhost\r\n");
        assertTrue(parser.parse(incomplete, incomplete.length).needsMore());
    }

    @Test
    void pipelinedBytesStayAfterTheFirstRequest() {
        byte[] message = bytes(
                "POST /echo HTTP/1.1\r\nHost: localhost\r\n\r\n"
                        + "GET /health HTTP/1.1\r\nHost: localhost\r\n\r\n");
        RequestParser.Result first = parser.parse(message, message.length);
        assertTrue(first.ok());
        assertEquals(0, first.request().body().length);
        assertEquals("POST", first.request().method());
        RequestParser.Result second = parser.parse(
                Arrays.copyOfRange(message, first.consumed(), message.length),
                message.length - first.consumed());
        assertTrue(second.ok());
        assertEquals("GET", second.request().method());
        assertEquals("/health", second.request().path());
    }

    @Test
    void connectionCloseWinsAndHttp10DefaultsToClose() {
        HttpRequest closed = parse(
                "GET /health HTTP/1.1\r\nHost: localhost\r\nConnection: keep-alive, close\r\n\r\n")
                .request();
        assertFalse(closed.keepAlive());
        HttpRequest old = parse("GET /health HTTP/1.0\r\n\r\n").request();
        assertEquals("HTTP/1.0", old.version());
        assertFalse(old.keepAlive());
        HttpRequest kept = parse("GET /health HTTP/1.0\r\nConnection: keep-alive\r\n\r\n").request();
        assertTrue(kept.keepAlive());
    }

    @Test
    void rejectsMalformedRequests() {
        assertError(400, "GET /health HTTP/1.1\nHost: localhost\n\n");
        assertError(400, "GET /health HTTP/1.1\r\n\r\n");
        assertError(400, "GET /health HTTP/1.1\r\nHost: localhost\r\nContent-Length: no\r\n\r\n");
        assertError(400, "GET /health HTTP/1.1\r\nHost: localhost\r\nContent-Length: 1\r\nContent-Length: 2\r\n\r\n");
        assertError(400, "GET http://localhost/health HTTP/1.1\r\nHost: localhost\r\n\r\n");
        assertError(400, "GET /%ZZ HTTP/1.1\r\nHost: localhost\r\n\r\n");
        assertError(400, "GET /%2fsecret HTTP/1.1\r\nHost: localhost\r\n\r\n");
        assertError(505, "GET /health HTTP/2.0\r\nHost: localhost\r\n\r\n");
        assertError(501, "POST /echo HTTP/1.1\r\nHost: localhost\r\nTransfer-Encoding: chunked\r\n\r\n");
        assertError(400, "POST /echo HTTP/1.1\r\nHost: localhost\r\nTransfer-Encoding: chunked\r\nContent-Length: 0\r\n\r\n");
    }

    @Test
    void enforcesSizeLimits() {
        RequestParser tiny = new RequestParser(32, 64, 4);
        String hugeHeader = "GET / HTTP/1.1\r\nHost: localhost\r\nX-Pad: " + "a".repeat(80) + "\r\n\r\n";
        RequestParser.Result headers = tiny.parse(bytes(hugeHeader), hugeHeader.length());
        assertTrue(headers.error());
        assertEquals(431, headers.status());

        String hugeBody = "POST / HTTP/1.1\r\nHost: localhost\r\nContent-Length: 9\r\n\r\n";
        RequestParser.Result body = tiny.parse(bytes(hugeBody), hugeBody.length());
        assertTrue(body.error());
        assertEquals(413, body.status());
        assertEquals("body too large", body.message());

        String longLine = "GET /" + "a".repeat(40) + " HTTP/1.1\r\nHost: localhost\r\n\r\n";
        RequestParser.Result line = tiny.parse(bytes(longLine), longLine.length());
        assertTrue(line.error());
        assertEquals(400, line.status());
    }

    @Test
    void sameContentLengthRepeatedIsAccepted() {
        RequestParser.Result result = parse(
                "POST /echo HTTP/1.1\r\nHost: localhost\r\nContent-Length: 0003\r\nContent-Length: 3\r\n\r\nabc");
        assertTrue(result.ok());
        assertArrayEquals("abc".getBytes(StandardCharsets.US_ASCII), result.request().body());
    }

    @Test
    void binaryBodyIsCopied() {
        byte[] head = bytes("POST /echo HTTP/1.1\r\nHost: localhost\r\nContent-Length: 3\r\n\r\n");
        byte[] message = concat(head, new byte[] {0, (byte) 0xFF, 1});
        RequestParser.Result result = parser.parse(message, message.length);
        assertTrue(result.ok());
        assertArrayEquals(new byte[] {0, (byte) 0xFF, 1}, result.request().body());
        message[head.length] = 9;
        assertEquals(0, result.request().body()[0]);
    }

    private void assertError(int status, String raw) {
        RequestParser.Result result = parse(raw);
        assertTrue(result.error(), raw);
        assertEquals(status, result.status(), raw);
        assertNull(result.request());
    }

    private RequestParser.Result parse(String raw) {
        byte[] message = bytes(raw);
        return parser.parse(message, message.length);
    }

    private static byte[] bytes(String raw) {
        return raw.getBytes(StandardCharsets.US_ASCII);
    }

    private static byte[] concat(byte[] left, byte[] right) {
        byte[] all = Arrays.copyOf(left, left.length + right.length);
        System.arraycopy(right, 0, all, left.length, right.length);
        return all;
    }
}
