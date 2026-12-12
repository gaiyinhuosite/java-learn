package io.github.gaiyinhuosite.minihttp;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

/**
 * Starts the server, issues a few requests, and exits. Pass a port to keep listening until the
 * process is interrupted.
 */
public final class Main {

    private Main() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length > 1) {
            throw new IllegalArgumentException("usage: Main [port]");
        }
        if (args.length == 1) {
            serve(parsePort(args[0]));
            return;
        }
        demo();
    }

    private static void demo() throws Exception {
        Path root = Files.createTempDirectory("mini-http-demo");
        try {
            Files.writeString(root.resolve("hello.txt"), "hello-static", StandardCharsets.UTF_8);
            try (MiniHttpServer server = start(0, root)) {
                System.out.println("listening 127.0.0.1:" + server.port());
                HttpClient client = HttpClient.newBuilder()
                        .version(HttpClient.Version.HTTP_1_1)
                        .connectTimeout(Duration.ofSeconds(2))
                        .build();
                print(client, server.port(), "GET", "/health", null);
                print(client, server.port(), "GET", "/users/7", null);
                print(client, server.port(), "POST", "/echo", "hello");
                print(client, server.port(), "GET", "/missing", null);
                print(client, server.port(), "GET", "/static/hello.txt", null);
                print(client, server.port(), "GET", "/boom", null);
            }
        } finally {
            Files.deleteIfExists(root.resolve("hello.txt"));
            Files.deleteIfExists(root);
        }
    }

    private static void serve(int port) throws IOException, InterruptedException {
        Path root = Files.createTempDirectory("mini-http-demo");
        Files.writeString(root.resolve("hello.txt"), "hello-static", StandardCharsets.UTF_8);
        MiniHttpServer server = start(port, root);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            server.close();
            try {
                Files.deleteIfExists(root.resolve("hello.txt"));
                Files.deleteIfExists(root);
            } catch (IOException ignored) {
                // the temp directory can be removed later
            }
        }, "mini-http-shutdown"));
        System.out.println("listening on http://127.0.0.1:" + server.port());
        System.out.println("static files: " + root.toAbsolutePath());
        Thread.currentThread().join();
    }

    private static MiniHttpServer start(int port, Path root) throws IOException {
        Router router = Router.builder()
                .get("/health", exchange -> exchange.response().text("ok"))
                .get("/users/:id", exchange -> exchange.response().text("user=" + exchange.pathParam("id")))
                .post("/echo", exchange -> exchange.response().text(bodyText(exchange)))
                .get("/boom", exchange -> {
                    throw new IllegalStateException("demo");
                })
                .files("/static", root)
                .build();
        return MiniHttpServer.start(
                ServerConfig.builder().port(port).build(),
                router,
                List.of(Middlewares.logging(System.out::println), Middlewares.exceptions(), Middlewares.timing()));
    }

    private static String bodyText(Exchange exchange) {
        return new String(exchange.request().body(), StandardCharsets.UTF_8);
    }

    private static void print(HttpClient client, int port, String method, String path, String body)
            throws Exception {
        java.net.http.HttpRequest.Builder builder = java.net.http.HttpRequest
                .newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(3));
        java.net.http.HttpRequest request = "POST".equals(method)
                ? builder.POST(java.net.http.HttpRequest.BodyPublishers.ofString(body)).build()
                : builder.GET().build();
        java.net.http.HttpResponse<String> response = client.send(
                request, java.net.http.HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        System.out.println(response.statusCode() + " " + response.body());
    }

    private static int parsePort(String text) {
        try {
            int port = Integer.parseInt(text);
            if (port < 0 || port > 65535) {
                throw new IllegalArgumentException("usage: Main [port]");
            }
            return port;
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("usage: Main [port]");
        }
    }
}
