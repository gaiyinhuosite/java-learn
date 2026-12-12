package io.github.gaiyinhuosite.ratelimit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class RateLimiterDemoTest {

    @Test
    void simulatedTrafficMatchesTheFourAlgorithms() {
        List<RateLimiterDemo.Row> rows = RateLimiterDemo.simulate();
        assertEquals(4, rows.size());
        expect(rows.get(0), "token-bucket", 10, 100_000_000L, 20, 6);
        expect(rows.get(1), "leaky-bucket", 10, 100_000_000L, 20, 6);
        expect(rows.get(2), "sliding-window-log", 10, 1_000_000_000L, 20, 0);
        expect(rows.get(3), "sliding-window-counter", 10, 1_100_000_000L, 19, 5);
    }

    @Test
    void mainPrintsTheSummaryTable() {
        PrintStream original = System.out;
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        System.setOut(new PrintStream(buffer, true, StandardCharsets.UTF_8));
        try {
            RateLimiterDemo.main(new String[0]);
        } finally {
            System.setOut(original);
        }
        String text = buffer.toString(StandardCharsets.UTF_8);
        assertTrue(text.contains("token-bucket"));
        assertTrue(text.contains("leaky-bucket"));
        assertTrue(text.contains("sliding-window-log"));
        assertTrue(text.contains("sliding-window-counter"));
        assertTrue(text.contains("1100"));
        assertTrue(text.contains("19"));
    }

    private static void expect(
            RateLimiterDemo.Row row,
            String name,
            int cold,
            long nextNanos,
            int steady,
            int skewed) {
        assertEquals(name, row.algorithm());
        assertEquals(cold, row.coldBurst());
        assertEquals(nextNanos, row.nextPermitNanos());
        assertEquals(steady, row.steady());
        assertEquals(skewed, row.skewedSecond());
    }
}
