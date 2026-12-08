package io.github.gaiyinhuosite.http;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Starts a server on an ephemeral port, sends four requests, prints one line each, and exits.
 */
public final class HttpServerDemo {

    public static void main(String[] args) throws Exception {
        HttpServer server = HttpServer.start(HttpServerConfig.builder().build());
        try {
            int port = server.port();
            System.out.println(summarize(call(port, request("GET", "/health", null))));
            System.out.println(summarize(call(port, request("POST", "/echo", "hello".getBytes(StandardCharsets.UTF_8)))));
            System.out.println(summarize(call(port, request("GET", "/missing", null))));
            System.out.println(summarize(call(port, request("GET", "/echo", null))));
        } finally {
            server.close();
        }
    }

    private static String summarize(Reply reply) {
        if (reply.status == 405) {
            return "405 Allow: " + reply.allow;
        }
        return reply.status + " " + new String(reply.body, StandardCharsets.UTF_8);
    }

    private static byte[] request(String method, String path, byte[] body) {
        StringBuilder head = new StringBuilder();
        head.append(method).append(' ').append(path).append(" HTTP/1.1\r\n");
        head.append("Host: localhost\r\n");
        head.append("Connection: close\r\n");
        if (body != null) {
            head.append("Content-Length: ").append(body.length).append("\r\n");
        }
        head.append("\r\n");
        byte[] prefix = head.toString().getBytes(StandardCharsets.US_ASCII);
        if (body == null || body.length == 0) {
            return prefix;
        }
        byte[] out = new byte[prefix.length + body.length];
        System.arraycopy(prefix, 0, out, 0, prefix.length);
        System.arraycopy(body, 0, out, prefix.length, body.length);
        return out;
    }

    private static Reply call(int port, byte[] request) throws IOException {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", port), 2000);
            socket.setSoTimeout(2000);
            socket.getOutputStream().write(request);
            socket.getOutputStream().flush();
            return read(socket.getInputStream());
        }
    }

    private static Reply read(InputStream in) throws IOException {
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
        }
        String text = raw.toString(StandardCharsets.ISO_8859_1);
        String block = text.substring(0, text.length() - 4);
        String[] lines = block.split("\r\n", -1);
        String[] parts = lines[0].split(" ", 3);
        int status = Integer.parseInt(parts[1]);
        String allow = "";
        int length = -1;
        for (int i = 1; i < lines.length; i++) {
            int colon = lines[i].indexOf(':');
            String name = lines[i].substring(0, colon).trim().toLowerCase(Locale.ROOT);
            String value = lines[i].substring(colon + 1).trim();
            if ("content-length".equals(name)) {
                length = Integer.parseInt(value);
            } else if ("allow".equals(name)) {
                allow = value;
            }
        }
        if (length < 0) {
            throw new IOException("missing content-length");
        }
        byte[] body = in.readNBytes(length);
        if (body.length != length) {
            throw new EOFException("short body");
        }
        return new Reply(status, allow, body);
    }

    private record Reply(int status, String allow, byte[] body) {}
}
