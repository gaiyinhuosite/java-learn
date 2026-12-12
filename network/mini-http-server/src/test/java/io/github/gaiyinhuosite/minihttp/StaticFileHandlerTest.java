package io.github.gaiyinhuosite.minihttp;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

@Timeout(5)
class StaticFileHandlerTest {

    @TempDir
    Path temp;

    @Test
    void servesFilesByExtensionAndBlocksEscape() throws Exception {
        Path root = Files.createDirectories(temp.resolve("www"));
        Path secret = temp.resolve("secret.txt");
        Files.writeString(secret, "SECRET");
        Files.writeString(root.resolve("hello.txt"), "hello");
        Files.writeString(root.resolve("index.html"), "<p>index</p>");
        Files.createDirectories(root.resolve("css"));
        Files.writeString(root.resolve("css/app.css"), "body{}");
        Files.write(root.resolve("pixel.png"), new byte[] {(byte) 0x89, 0x50, 0x4E, 0x47});
        Files.createSymbolicLink(root.resolve("link.txt"), secret);

        StaticFileHandler handler = new StaticFileHandler(root, "/static");
        HttpResponse hello = handle(handler, "/static/hello.txt");
        assertEquals(200, hello.status());
        assertEquals("hello", text(hello));
        assertEquals("text/plain; charset=utf-8", hello.header("Content-Type"));

        HttpResponse css = handle(handler, "/static/css/app.css");
        assertEquals("text/css; charset=utf-8", css.header("Content-Type"));
        assertEquals("body{}", text(css));

        HttpResponse png = handle(handler, "/static/pixel.png");
        assertEquals("image/png", png.header("Content-Type"));
        assertArrayEquals(new byte[] {(byte) 0x89, 0x50, 0x4E, 0x47}, png.body());

        HttpResponse index = handle(handler, "/static");
        assertEquals(200, index.status());
        assertEquals("<p>index</p>", text(index));
        assertEquals("text/html; charset=utf-8", index.header("Content-Type"));

        HttpResponse missing = handle(handler, "/static/missing.txt");
        assertEquals(404, missing.status());

        HttpResponse dots = handle(handler, "/static/../secret.txt");
        assertEquals(403, dots.status());
        assertFalse(text(dots).contains("SECRET"));

        HttpResponse encoded = handle(handler, "/static/%2e%2e/secret.txt");
        assertEquals(403, encoded.status());
        assertFalse(text(encoded).contains("SECRET"));

        HttpResponse nested = handle(handler, "/static/css/../../secret.txt");
        assertEquals(403, nested.status());

        HttpResponse link = handle(handler, "/static/link.txt");
        assertEquals(403, link.status());
        assertFalse(text(link).contains("SECRET"));
    }

    @Test
    void mimeTypesCoverTheCommonExtensions() {
        assertEquals("application/json", MimeTypes.of("data.json"));
        assertEquals("text/javascript; charset=utf-8", MimeTypes.of("app.JS"));
        assertEquals("image/jpeg", MimeTypes.of("photo.jpeg"));
        assertEquals("application/octet-stream", MimeTypes.of("noext"));
        assertEquals("application/octet-stream", MimeTypes.of("trailing."));
    }

    private static HttpResponse handle(StaticFileHandler handler, String target) throws Exception {
        String raw = "GET " + target + " HTTP/1.1\r\nHost: localhost\r\n\r\n";
        byte[] bytes = raw.getBytes(StandardCharsets.US_ASCII);
        HttpRequest request = new RequestParser(8192, 32 * 1024, 1024).parse(bytes, bytes.length).request();
        HttpResponse response = new HttpResponse();
        handler.handle(new Exchange(request, response));
        return response;
    }

    private static String text(HttpResponse response) {
        return new String(response.body(), StandardCharsets.UTF_8);
    }
}
