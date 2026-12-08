package io.github.gaiyinhuosite.http;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Status, headers, and body. {@link #write} always emits {@code Content-Length} and
 * {@code Connection}, and it always ends header lines with CRLF. A handler that sets those two
 * headers itself is rejected so the bytes on the wire match the body we actually write.
 */
public final class HttpResponse {

    private final int status;
    private final String reason;
    private final byte[] body;
    private final LinkedHashMap<String, String> headers = new LinkedHashMap<>();

    private HttpResponse(int status, String reason, byte[] body) {
        if (status < 100 || status > 599) {
            throw new IllegalArgumentException("status");
        }
        this.status = status;
        this.reason = checkReason(reason);
        this.body = Objects.requireNonNull(body, "body");
    }

    public static HttpResponse text(int status, String reason, String body) {
        Objects.requireNonNull(body, "body");
        HttpResponse response = new HttpResponse(status, reason, body.getBytes(StandardCharsets.UTF_8));
        response.header("Content-Type", "text/plain; charset=utf-8");
        return response;
    }

    public static HttpResponse bytes(int status, String reason, byte[] body, String contentType) {
        Objects.requireNonNull(body, "body");
        HttpResponse response = new HttpResponse(status, reason, body);
        response.header("Content-Type", Objects.requireNonNull(contentType, "contentType"));
        return response;
    }

    public HttpResponse header(String name, String value) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(value, "value");
        if (!HttpTokens.isToken(name) || "content-length".equals(normalized(name)) || "connection".equals(normalized(name))) {
            throw new IllegalArgumentException("header name");
        }
        if (!isVisibleHeaderValue(value)) {
            throw new IllegalArgumentException("header value");
        }
        headers.put(name, value);
        return this;
    }

    void write(OutputStream out, String version, boolean keepAlive) throws IOException {
        StringBuilder head = new StringBuilder(128);
        head.append(version).append(' ').append(status).append(' ').append(reason).append("\r\n");
        for (Map.Entry<String, String> entry : headers.entrySet()) {
            head.append(entry.getKey()).append(": ").append(entry.getValue()).append("\r\n");
        }
        head.append("Content-Length: ").append(body.length).append("\r\n");
        head.append("Connection: ").append(keepAlive ? "keep-alive" : "close").append("\r\n");
        head.append("\r\n");
        out.write(head.toString().getBytes(StandardCharsets.US_ASCII));
        if (body.length > 0) {
            out.write(body);
        }
        out.flush();
    }

    static String reasonPhrase(int status) {
        return switch (status) {
            case 200 -> "OK";
            case 400 -> "Bad Request";
            case 404 -> "Not Found";
            case 405 -> "Method Not Allowed";
            case 408 -> "Request Timeout";
            case 413 -> "Content Too Large";
            case 431 -> "Request Header Fields Too Large";
            case 500 -> "Internal Server Error";
            case 501 -> "Not Implemented";
            case 503 -> "Service Unavailable";
            case 505 -> "HTTP Version Not Supported";
            default -> "Error";
        };
    }

    static boolean isVisibleHeaderValue(String value) {
        if (value.length() > 200) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c < 0x20 || c > 0x7e) {
                return false;
            }
        }
        return true;
    }

    private static String checkReason(String reason) {
        Objects.requireNonNull(reason, "reason");
        if (reason.isEmpty() || !isVisibleHeaderValue(reason) || reason.charAt(0) == ' ' || reason.charAt(reason.length() - 1) == ' ') {
            throw new IllegalArgumentException("reason");
        }
        return reason;
    }

    private static String normalized(String name) {
        return name.toLowerCase(Locale.ROOT);
    }
}
