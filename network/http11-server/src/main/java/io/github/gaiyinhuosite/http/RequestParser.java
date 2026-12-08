package io.github.gaiyinhuosite.http;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Turns socket bytes into one {@link HttpRequest}.
 *
 * <p>Only {@code Content-Length} bodies are read, and they are read to exactly that many bytes.
 * No {@code Content-Length} and no {@code Transfer-Encoding} means an empty body; the next byte
 * belongs to the next request. Any {@code Transfer-Encoding} is 501. We do not skip a chunked
 * body and pretend it was empty.
 */
final class RequestParser {

    private final HttpServerConfig config;

    RequestParser(HttpServerConfig config) {
        this.config = config;
    }

    /** Null when the peer closed before this request started. */
    HttpRequest parse(RequestReader reader) throws IOException, ProtocolException, IdleTimeoutException {
        reader.startRequest();
        byte[] requestLine = reader.readLine(config.maxRequestLineBytes(), 400, "request line too long");
        if (requestLine == null) {
            return null;
        }
        ParsedLine line = parseRequestLine(requestLine);
        Map<String, List<String>> headers = readHeaders(reader);
        rejectTransferEncoding(headers);
        if (line.minor >= 1 && !validHost(headers)) {
            throw ProtocolException.of(400, "host required");
        }
        int contentLength = contentLength(headers);
        byte[] body = reader.readExact(contentLength);
        return new HttpRequest(line.method, line.target, line.path, line.query, line.minor, headers, body);
    }

    private Map<String, List<String>> readHeaders(RequestReader reader)
            throws IOException, ProtocolException, IdleTimeoutException {
        Map<String, List<String>> headers = new LinkedHashMap<>();
        int total = 0;
        while (true) {
            byte[] line = reader.readLine(config.maxHeaderLineBytes(), 431, "header too large");
            if (line == null) {
                throw ProtocolException.of(400, "unexpected eof");
            }
            if (line.length == 0) {
                break;
            }
            total += line.length;
            if (total > config.maxHeaderBytes()) {
                throw ProtocolException.of(431, "header too large");
            }
            addHeader(headers, line);
        }
        Map<String, List<String>> frozen = new LinkedHashMap<>();
        for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
            frozen.put(entry.getKey(), List.copyOf(entry.getValue()));
        }
        return Collections.unmodifiableMap(frozen);
    }

    private int contentLength(Map<String, List<String>> headers) throws ProtocolException {
        List<String> values = headers.get("content-length");
        if (values == null || values.isEmpty()) {
            return 0;
        }
        long length = -1L;
        for (String value : values) {
            long parsed = parseLength(value);
            if (length < 0L) {
                length = parsed;
            } else if (length != parsed) {
                throw ProtocolException.of(400, "conflicting content-length");
            }
        }
        if (length > config.maxBodyBytes()) {
            throw ProtocolException.of(413, "body too large");
        }
        return (int) length;
    }

    private static void rejectTransferEncoding(Map<String, List<String>> headers) throws ProtocolException {
        List<String> values = headers.get("transfer-encoding");
        if (values == null || values.isEmpty()) {
            return;
        }
        for (String value : values) {
            for (String token : value.split(",")) {
                if ("chunked".equals(token.trim().toLowerCase(Locale.ROOT))) {
                    throw ProtocolException.of(501, "chunked not supported");
                }
            }
        }
        throw ProtocolException.of(501, "transfer-encoding not supported");
    }

    private static boolean validHost(Map<String, List<String>> headers) {
        List<String> host = headers.get("host");
        return host != null && host.size() == 1 && !host.get(0).isEmpty();
    }

    private static void addHeader(Map<String, List<String>> headers, byte[] line) throws ProtocolException {
        String text = new String(line, StandardCharsets.ISO_8859_1);
        char first = text.charAt(0);
        if (first == ' ' || first == '\t') {
            throw ProtocolException.of(400, "folded header");
        }
        int colon = text.indexOf(':');
        if (colon <= 0) {
            throw ProtocolException.of(400, "bad header");
        }
        String name = text.substring(0, colon);
        if (!HttpTokens.isToken(name)) {
            throw ProtocolException.of(400, "bad header name");
        }
        String value = stripValue(text.substring(colon + 1));
        headers.computeIfAbsent(name.toLowerCase(Locale.ROOT), key -> new ArrayList<>()).add(value);
    }

    private static String stripValue(String raw) throws ProtocolException {
        int start = 0;
        int end = raw.length();
        while (start < end && isOws(raw.charAt(start))) {
            start++;
        }
        while (end > start && isOws(raw.charAt(end - 1))) {
            end--;
        }
        String value = raw.substring(start, end);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\t') {
                continue;
            }
            if (c < 0x20 || c == 0x7f) {
                throw ProtocolException.of(400, "bad header value");
            }
        }
        return value;
    }

    private static boolean isOws(char c) {
        return c == ' ' || c == '\t';
    }

    private static long parseLength(String raw) throws ProtocolException {
        if (raw.isEmpty() || raw.length() > 19) {
            throw ProtocolException.of(400, "bad content-length");
        }
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c < '0' || c > '9') {
                throw ProtocolException.of(400, "bad content-length");
            }
        }
        try {
            return Long.parseLong(raw);
        } catch (NumberFormatException e) {
            throw ProtocolException.of(400, "bad content-length");
        }
    }

    private static ParsedLine parseRequestLine(byte[] bytes) throws ProtocolException {
        String line = ascii(bytes);
        int first = line.indexOf(' ');
        int second = first < 0 ? -1 : line.indexOf(' ', first + 1);
        if (first <= 0 || second <= first + 1 || line.indexOf(' ', second + 1) >= 0) {
            throw ProtocolException.of(400, "bad request line");
        }
        String method = line.substring(0, first);
        String target = line.substring(first + 1, second);
        String version = line.substring(second + 1);
        if (!HttpTokens.isToken(method)) {
            throw ProtocolException.of(400, "bad method");
        }
        int minor = minorVersion(version);
        int queryAt = target.indexOf('?');
        String path = queryAt < 0 ? target : target.substring(0, queryAt);
        String query = queryAt < 0 ? "" : target.substring(queryAt + 1);
        if (path.isEmpty() || path.charAt(0) != '/') {
            throw ProtocolException.of(400, "unsupported target");
        }
        checkTarget(path);
        checkTarget(query);
        return new ParsedLine(method, target, path, query, minor);
    }

    private static int minorVersion(String version) throws ProtocolException {
        if ("HTTP/1.1".equals(version)) {
            return 1;
        }
        if ("HTTP/1.0".equals(version)) {
            return 0;
        }
        if (version.startsWith("HTTP/")) {
            throw ProtocolException.of(505, "unsupported version");
        }
        throw ProtocolException.of(400, "bad version");
    }

    private static void checkTarget(String value) throws ProtocolException {
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c <= 0x20 || c >= 0x7f) {
                throw ProtocolException.of(400, "bad target");
            }
        }
    }

    private static String ascii(byte[] bytes) throws ProtocolException {
        for (byte b : bytes) {
            int c = b & 0xff;
            if (c < 0x20 || c > 0x7e) {
                throw ProtocolException.of(400, "bad request line");
            }
        }
        return new String(bytes, StandardCharsets.US_ASCII);
    }

    private static final class ParsedLine {
        private final String method;
        private final String target;
        private final String path;
        private final String query;
        private final int minor;

        private ParsedLine(String method, String target, String path, String query, int minor) {
            this.method = method;
            this.target = target;
            this.path = path;
            this.query = query;
            this.minor = minor;
        }
    }
}
