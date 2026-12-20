package io.github.gaiyinhuosite.dns;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class MainTest {

    @Test
    void demoQueriesTheLocalFakeServer() {
        Result result = run("--demo");
        assertEquals(0, result.code);
        assertTrue(result.out.contains("192.0.2.10"));
        assertTrue(result.out.contains("cname www.example.test -> example.test"));
        assertTrue(result.out.contains("MX 10 mail.example.test"));
        assertTrue(result.out.contains("TXT \"v=demo1\" \"lab\""));
        assertTrue(result.out.contains("AAAA"));
    }

    @Test
    void queryAgainstFakeServer() {
        try (FakeDnsServer server = Main.demoZone()) {
            Result result = run("--server", "127.0.0.1", "--port", Integer.toString(server.port()), "example.test", "A");
            assertEquals(0, result.code);
            assertTrue(result.out.contains("192.0.2.10"));
        }
    }

    @Test
    void helpAndUsageErrors() {
        Result help = run("--help");
        assertEquals(0, help.code);
        assertTrue(help.out.startsWith("Usage:"));

        Result missing = run();
        assertEquals(2, missing.code);
        assertTrue(missing.err.contains("expected a name"));

        Result type = run("example.test", "NS");
        assertEquals(2, type.code);
        assertTrue(type.err.contains("unsupported record type"));
    }

    private static Result run(String... args) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        int code = Main.run(
                args,
                new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8));
        return new Result(code, out.toString(StandardCharsets.UTF_8), err.toString(StandardCharsets.UTF_8));
    }

    private record Result(int code, String out, String err) {}
}
