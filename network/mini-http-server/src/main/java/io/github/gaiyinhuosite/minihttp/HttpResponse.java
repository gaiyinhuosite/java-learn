package io.github.gaiyinhuosite.minihttp;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Mutable response assembled by a handler. The server writes {@code Content-Length} and
 * {@code Connection}; values set for those names are ignored on the wire.
 */
public final class HttpResponse {

    private int status = 200;
    private String reason = "OK";
    private final Map<String, String> headers = new LinkedHashMap<>();
    private byte[] body = new byte[0];
    private boolean keepAlive = true;

    public HttpResponse() {
    }

    public int status() {
        return status;
    }

    public String reason() {
        return reason;
    }

    public HttpResponse status(int code) {
        if (code < 100 || code > 599) {
            throw new IllegalArgumentException("status");
        }
        this.status = code;
        this.reason = reasonPhrase(code);
        return this;
    }

    public boolean keepAlive() {
        return keepAlive;
    }

    public HttpResponse keepAlive(boolean keepAlive) {
        this.keepAlive = keepAlive;
        return this;
    }

    public String header(String name) {
        Objects.requireNonNull(name, "name");
        for (Map.Entry<String, String> entry : headers.entrySet()) {
            if (entry.getKey().equalsIgnoreCase(name)) {
                return entry.getValue();
            }
        }
        return null;
    }

    public HttpResponse header(String name, String value) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(value, "value");
        checkHeader(name, value);
        String previous = null;
        for (String key : headers.keySet()) {
            if (key.equalsIgnoreCase(name)) {
                previous = key;
                break;
            }
        }
        if (previous != null) {
            headers.remove(previous);
        }
        headers.put(name, value);
        return this;
    }

    public HttpResponse contentType(String value) {
        return header("Content-Type", value);
    }

    public HttpResponse text(String value) {
        this.body = Objects.requireNonNull(value, "value").getBytes(StandardCharsets.UTF_8);
        return contentType("text/plain; charset=utf-8");
    }

    public HttpResponse html(String value) {
        this.body = Objects.requireNonNull(value, "value").getBytes(StandardCharsets.UTF_8);
        return contentType("text/html; charset=utf-8");
    }

    public HttpResponse json(String value) {
        this.body = Objects.requireNonNull(value, "value").getBytes(StandardCharsets.UTF_8);
        return contentType("application/json");
    }

    public HttpResponse body(byte[] value) {
        Objects.requireNonNull(value, "value");
        this.body = Arrays.copyOf(value, value.length);
        return this;
    }

    public byte[] body() {
        return body;
    }

    byte[] toWire(String version) {
        Objects.requireNonNull(version, "version");
        StringBuilder head = new StringBuilder(128 + headers.size() * 32);
        head.append(version).append(' ').append(status).append(' ').append(reason).append("\r\n");
        for (Map.Entry<String, String> entry : headers.entrySet()) {
            if (suppressed(entry.getKey())) {
                continue;
            }
            head.append(entry.getKey()).append(": ").append(entry.getValue()).append("\r\n");
        }
        head.append("Content-Length: ").append(body.length).append("\r\n");
        head.append("Connection: ").append(keepAlive ? "keep-alive" : "close").append("\r\n");
        head.append("\r\n");
        byte[] prefix = head.toString().getBytes(StandardCharsets.ISO_8859_1);
        byte[] wire = new byte[prefix.length + body.length];
        System.arraycopy(prefix, 0, wire, 0, prefix.length);
        System.arraycopy(body, 0, wire, prefix.length, body.length);
        return wire;
    }

    private static boolean suppressed(String name) {
        return name.equalsIgnoreCase("Content-Length")
                || name.equalsIgnoreCase("Connection")
                || name.equalsIgnoreCase("Transfer-Encoding");
    }

    private static void checkHeader(String name, String value) {
        if (!isToken(name)) {
            throw new IllegalArgumentException("header name");
        }
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\t') {
                continue;
            }
            if (c < 0x20 || c == 0x7F || c > 0xFF) {
                throw new IllegalArgumentException("header value");
            }
        }
    }

    private static boolean isToken(String name) {
        if (name.isEmpty()) {
            return false;
        }
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c <= 32 || c >= 127) {
                return false;
            }
            if ("()<>@,;:\\\"/[]?={}".indexOf(c) >= 0) {
                return false;
            }
        }
        return true;
    }

    static String reasonPhrase(int code) {
        return switch (code) {
            case 200 -> "OK";
            case 201 -> "Created";
            case 204 -> "No Content";
            case 400 -> "Bad Request";
            case 403 -> "Forbidden";
            case 404 -> "Not Found";
            case 405 -> "Method Not Allowed";
            case 413 -> "Content Too Large";
            case 431 -> "Request Header Fields Too Large";
            case 500 -> "Internal Server Error";
            case 501 -> "Not Implemented";
            case 503 -> "Service Unavailable";
            case 505 -> "HTTP Version Not Supported";
            default -> "Status";
        };
    }
}
