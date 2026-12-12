package io.github.gaiyinhuosite.minihttp;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Incremental HTTP/1.0 and HTTP/1.1 parser. A missing {@code Content-Length} means there is no
 * body. {@code Transfer-Encoding} is rejected so a chunked body is never treated as the next
 * request.
 */
public final class RequestParser {

    private static final int MAX_HEADERS = 100;

    private final int maxRequestLineBytes;
    private final int maxHeaderBytes;
    private final int maxBodyBytes;

    public RequestParser(int maxRequestLineBytes, int maxHeaderBytes, int maxBodyBytes) {
        if (maxRequestLineBytes < 16) {
            throw new IllegalArgumentException("maxRequestLineBytes");
        }
        if (maxHeaderBytes < maxRequestLineBytes) {
            throw new IllegalArgumentException("maxHeaderBytes");
        }
        if (maxBodyBytes < 0) {
            throw new IllegalArgumentException("maxBodyBytes");
        }
        this.maxRequestLineBytes = maxRequestLineBytes;
        this.maxHeaderBytes = maxHeaderBytes;
        this.maxBodyBytes = maxBodyBytes;
    }

    public Result parse(byte[] data, int length) {
        if (data == null) {
            throw new NullPointerException("data");
        }
        if (length < 0 || length > data.length) {
            throw new IllegalArgumentException("length");
        }
        int headerEnd = findHeaderEnd(data, length);
        if (headerEnd < 0) {
            if (hasLoneLfOrNul(data, length) || hasBareCr(data, length)) {
                return Result.error(400, "bad request");
            }
            int lineBreak = findCrlf(data, length, 0);
            if (lineBreak < 0 && length > maxRequestLineBytes) {
                return Result.error(400, "bad request");
            }
            if (lineBreak > maxRequestLineBytes) {
                return Result.error(400, "bad request");
            }
            if (length > maxHeaderBytes) {
                return Result.error(431, "headers too large");
            }
            return Result.needMore();
        }
        if (hasLoneLfOrNul(data, headerEnd) || hasBareCr(data, headerEnd)) {
            return Result.error(400, "bad request");
        }
        int lineBreak = findCrlf(data, headerEnd, 0);
        if (lineBreak < 0 || lineBreak > maxRequestLineBytes) {
            return Result.error(400, "bad request");
        }
        if (headerEnd > maxHeaderBytes) {
            return Result.error(431, "headers too large");
        }
        String requestLine = ascii(data, 0, lineBreak);
        if (requestLine == null) {
            return Result.error(400, "bad request");
        }
        int sp1 = requestLine.indexOf(' ');
        int sp2 = sp1 < 0 ? -1 : requestLine.indexOf(' ', sp1 + 1);
        if (sp1 <= 0 || sp2 < 0 || requestLine.indexOf(' ', sp2 + 1) >= 0) {
            return Result.error(400, "bad request");
        }
        String method = requestLine.substring(0, sp1);
        String target = requestLine.substring(sp1 + 1, sp2);
        String versionToken = requestLine.substring(sp2 + 1);
        if (!isToken(method) || method.length() > 20 || target.isEmpty()) {
            return Result.error(400, "bad request");
        }
        int minor = minorVersion(versionToken);
        if (minor == -400) {
            return Result.error(400, "bad request");
        }
        if (minor == -505) {
            return Result.error(505, "version not supported");
        }
        if (!target.startsWith("/") || target.indexOf('#') >= 0) {
            return Result.error(400, "bad request");
        }
        int queryAt = target.indexOf('?');
        String rawPath = queryAt < 0 ? target : target.substring(0, queryAt);
        String rawQuery = queryAt < 0 ? "" : target.substring(queryAt + 1);
        String path = decodePath(rawPath);
        if (path == null) {
            return Result.error(400, "bad request");
        }
        Map<String, List<String>> query;
        try {
            query = decodeQuery(rawQuery);
        } catch (IllegalArgumentException ex) {
            return Result.error(400, "bad request");
        }

        Map<String, List<String>> headers = new LinkedHashMap<>();
        int cursor = lineBreak + 2;
        int headerCount = 0;
        while (cursor < headerEnd) {
            int next = findCrlf(data, headerEnd, cursor);
            if (next < 0) {
                return Result.error(400, "bad request");
            }
            if (next == cursor) {
                if (next + 2 != headerEnd) {
                    return Result.error(400, "bad request");
                }
                break;
            }
            headerCount++;
            if (headerCount > MAX_HEADERS) {
                return Result.error(431, "headers too large");
            }
            String line = latin1(data, cursor, next - cursor);
            int colon = line.indexOf(':');
            if (colon <= 0) {
                return Result.error(400, "bad request");
            }
            String name = line.substring(0, colon);
            if (!isToken(name) || name.length() > 256) {
                return Result.error(400, "bad request");
            }
            String value = line.substring(colon + 1).trim();
            if (hasCtl(value)) {
                return Result.error(400, "bad request");
            }
            headers.computeIfAbsent(name.toLowerCase(Locale.ROOT), key -> new ArrayList<>()).add(value);
            cursor = next + 2;
        }

        List<String> hosts = headers.getOrDefault("host", List.of());
        if (hosts.size() > 1 || (minor >= 1 && (hosts.size() != 1 || hosts.get(0).isEmpty()))) {
            return Result.error(400, "bad request");
        }
        if (headers.containsKey("transfer-encoding")) {
            if (headers.containsKey("content-length")) {
                return Result.error(400, "bad request");
            }
            return Result.error(501, "not implemented");
        }
        long contentLength = 0L;
        List<String> lengths = headers.get("content-length");
        if (lengths != null) {
            Long parsed = null;
            for (String raw : lengths) {
                if (!isDigits(raw)) {
                    return Result.error(400, "bad request");
                }
                long value = Long.parseLong(raw);
                if (parsed == null) {
                    parsed = Long.valueOf(value);
                } else if (parsed.longValue() != value) {
                    return Result.error(400, "bad request");
                }
            }
            if (parsed == null) {
                return Result.error(400, "bad request");
            }
            contentLength = parsed.longValue();
        }
        if (contentLength > maxBodyBytes) {
            return Result.error(413, "body too large");
        }
        int total = headerEnd + (int) contentLength;
        if (length < total) {
            return Result.needMore();
        }
        byte[] body = Arrays.copyOfRange(data, headerEnd, total);
        Map<String, List<String>> frozenHeaders = freeze(headers);
        boolean keepAlive = keepAlive(minor, frozenHeaders);
        String version = minor == 0 ? "HTTP/1.0" : "HTTP/1.1";
        HttpRequest request = new HttpRequest(
                method,
                target,
                path,
                rawQuery,
                version,
                freeze(query),
                frozenHeaders,
                body,
                keepAlive);
        return Result.ok(request, total);
    }

    private static boolean keepAlive(int minor, Map<String, List<String>> headers) {
        boolean close = false;
        boolean keep = false;
        for (String value : headers.getOrDefault("connection", List.of())) {
            int start = 0;
            while (start <= value.length()) {
                int comma = value.indexOf(',', start);
                int end = comma < 0 ? value.length() : comma;
                String token = value.substring(start, end).trim().toLowerCase(Locale.ROOT);
                if (token.equals("close")) {
                    close = true;
                } else if (token.equals("keep-alive")) {
                    keep = true;
                }
                if (comma < 0) {
                    break;
                }
                start = comma + 1;
            }
        }
        if (close) {
            return false;
        }
        if (minor == 0) {
            return keep;
        }
        return true;
    }

    private static Map<String, List<String>> freeze(Map<String, List<String>> source) {
        Map<String, List<String>> copy = new LinkedHashMap<>();
        for (Map.Entry<String, List<String>> entry : source.entrySet()) {
            copy.put(entry.getKey(), List.copyOf(entry.getValue()));
        }
        return Collections.unmodifiableMap(copy);
    }

    private static String decodePath(String rawPath) {
        if (rawPath.isEmpty() || rawPath.charAt(0) != '/') {
            return null;
        }
        String[] parts = rawPath.split("/", -1);
        StringBuilder built = new StringBuilder(rawPath.length());
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) {
                built.append('/');
            }
            String decoded;
            try {
                decoded = decodeComponent(parts[i], false);
            } catch (IllegalArgumentException ex) {
                return null;
            }
            if (decoded.indexOf('/') >= 0 || decoded.indexOf('\\') >= 0 || decoded.indexOf('\0') >= 0) {
                return null;
            }
            built.append(decoded);
        }
        String path = built.toString();
        if (path.isEmpty()) {
            return null;
        }
        return HttpPaths.stripTrailingSlash(path);
    }

    private static Map<String, List<String>> decodeQuery(String rawQuery) {
        Map<String, List<String>> query = new LinkedHashMap<>();
        if (rawQuery.isEmpty()) {
            return query;
        }
        int start = 0;
        while (start <= rawQuery.length()) {
            int amp = rawQuery.indexOf('&', start);
            int end = amp < 0 ? rawQuery.length() : amp;
            if (end > start) {
                String pair = rawQuery.substring(start, end);
                int eq = pair.indexOf('=');
                String key = decodeComponent(eq < 0 ? pair : pair.substring(0, eq), true);
                String value = eq < 0 ? "" : decodeComponent(pair.substring(eq + 1), true);
                if (key.isEmpty() || key.indexOf('\0') >= 0 || value.indexOf('\0') >= 0) {
                    throw new IllegalArgumentException("query");
                }
                query.computeIfAbsent(key, ignored -> new ArrayList<>()).add(value);
            }
            if (amp < 0) {
                break;
            }
            start = amp + 1;
        }
        return query;
    }

    private static String decodeComponent(String raw, boolean plusIsSpace) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == '+' && plusIsSpace) {
                bytes.write(' ');
                continue;
            }
            if (c == '%') {
                if (i + 2 >= raw.length()) {
                    throw new IllegalArgumentException("bad encoding");
                }
                int hi = hex(raw.charAt(i + 1));
                int lo = hex(raw.charAt(i + 2));
                if (hi < 0 || lo < 0) {
                    throw new IllegalArgumentException("bad encoding");
                }
                bytes.write((hi << 4) | lo);
                i += 2;
                continue;
            }
            if (c > 127) {
                throw new IllegalArgumentException("bad encoding");
            }
            bytes.write(c);
        }
        CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        try {
            return decoder.decode(ByteBuffer.wrap(bytes.toByteArray())).toString();
        } catch (CharacterCodingException ex) {
            throw new IllegalArgumentException("bad encoding");
        }
    }

    private static int hex(char c) {
        if (c >= '0' && c <= '9') {
            return c - '0';
        }
        if (c >= 'a' && c <= 'f') {
            return c - 'a' + 10;
        }
        if (c >= 'A' && c <= 'F') {
            return c - 'A' + 10;
        }
        return -1;
    }

    private static boolean isDigits(String value) {
        if (value.isEmpty() || value.length() > 18) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        return true;
    }

    private static boolean hasCtl(String value) {
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\t') {
                continue;
            }
            if (c < 0x20 || c == 0x7F) {
                return true;
            }
        }
        return false;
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

    /** {@code 0} or {@code 1} when supported, {@code -400} or {@code -505} otherwise. */
    private static int minorVersion(String version) {
        if (version.equals("HTTP/1.1")) {
            return 1;
        }
        if (version.equals("HTTP/1.0")) {
            return 0;
        }
        if (version.length() == 8
                && version.startsWith("HTTP/")
                && version.charAt(6) == '.'
                && isDigit(version.charAt(5))
                && isDigit(version.charAt(7))) {
            return -505;
        }
        return -400;
    }

    private static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }

    private static String ascii(byte[] data, int offset, int length) {
        for (int i = offset; i < offset + length; i++) {
            if ((data[i] & 0xFF) >= 128) {
                return null;
            }
        }
        return new String(data, offset, length, StandardCharsets.US_ASCII);
    }

    private static String latin1(byte[] data, int offset, int length) {
        return new String(data, offset, length, StandardCharsets.ISO_8859_1);
    }

    private static int findHeaderEnd(byte[] data, int length) {
        for (int i = 0; i + 3 < length; i++) {
            if (data[i] == '\r' && data[i + 1] == '\n' && data[i + 2] == '\r' && data[i + 3] == '\n') {
                return i + 4;
            }
        }
        return -1;
    }

    private static int findCrlf(byte[] data, int length, int from) {
        for (int i = from; i + 1 < length; i++) {
            if (data[i] == '\r' && data[i + 1] == '\n') {
                return i;
            }
        }
        return -1;
    }

    private static boolean hasLoneLfOrNul(byte[] data, int length) {
        for (int i = 0; i < length; i++) {
            if (data[i] == 0) {
                return true;
            }
            if (data[i] == '\n' && (i == 0 || data[i - 1] != '\r')) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasBareCr(byte[] data, int length) {
        for (int i = 0; i < length; i++) {
            if (data[i] != '\r') {
                continue;
            }
            // A trailing CR may be the first byte of a CRLF that has not arrived yet.
            if (i + 1 >= length) {
                break;
            }
            if (data[i + 1] != '\n') {
                return true;
            }
        }
        return false;
    }

    /** Outcome of one parse attempt against the bytes currently buffered. */
    public static final class Result {

        private final boolean needMore;
        private final int status;
        private final String message;
        private final HttpRequest request;
        private final int consumed;

        private Result(boolean needMore, int status, String message, HttpRequest request, int consumed) {
            this.needMore = needMore;
            this.status = status;
            this.message = message;
            this.request = request;
            this.consumed = consumed;
        }

        static Result needMore() {
            return new Result(true, 0, null, null, 0);
        }

        static Result error(int status, String message) {
            return new Result(false, status, message, null, 0);
        }

        static Result ok(HttpRequest request, int consumed) {
            return new Result(false, 0, null, request, consumed);
        }

        public boolean needsMore() {
            return needMore;
        }

        public boolean ok() {
            return request != null;
        }

        public boolean error() {
            return !needMore && request == null;
        }

        public int status() {
            return status;
        }

        public String message() {
            return message;
        }

        public HttpRequest request() {
            return request;
        }

        public int consumed() {
            return consumed;
        }
    }
}
