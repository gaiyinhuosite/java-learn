package io.github.gaiyinhuosite.scheduler;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

class MainTest {

    @Test
    @Timeout(30)
    void demoPrintsTelemetryForEveryStage() throws Exception {
        String report = Main.run(2);
        assertTrue(report.contains("work-stealing etl  parallelism=2  tasks=27"));
        assertTrue(report.contains("discover"));
        assertTrue(report.contains("extract.shard.0"));
        assertTrue(report.contains("clean.shard.7"));
        assertTrue(report.contains("merge"));
        assertTrue(report.contains("audit.shard.3"));
        assertTrue(report.contains("publish"));
        assertEquals(27, count(report, "SUCCESS"));
        assertTrue(report.contains("submitted=27 completed=27"));
        assertTrue(report.contains("pending=0"));
        assertTrue(report.contains("checksum="));
        assertTrue(report.contains("share"));
    }

    @Test
    @Timeout(30)
    void mainPrintsTheSameReport() throws Exception {
        PrintStream original = System.out;
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        System.setOut(new PrintStream(buffer, true, StandardCharsets.UTF_8));
        try {
            Main.main(new String[] {"2"});
        } finally {
            System.setOut(original);
        }
        String text = buffer.toString(StandardCharsets.UTF_8);
        assertTrue(text.contains("publish"));
        assertTrue(text.contains("submitted=27 completed=27"));
    }

    @Test
    void rejectsBadArguments() {
        assertThrows(IllegalArgumentException.class, () -> Main.main(new String[] {"1", "2"}));
        assertThrows(IllegalArgumentException.class, () -> Main.parallelism(new String[] {"0"}));
        assertTrue(Main.parallelism(new String[0]) >= 2);
    }

    private static int count(String text, String token) {
        int found = 0;
        int from = 0;
        while (true) {
            int at = text.indexOf(token, from);
            if (at < 0) {
                return found;
            }
            found++;
            from = at + token.length();
        }
    }
}
