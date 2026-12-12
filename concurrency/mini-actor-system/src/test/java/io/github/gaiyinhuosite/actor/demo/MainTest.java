package io.github.gaiyinhuosite.actor.demo;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

@Timeout(20)
class MainTest {

    @Test
    void demoConservesMoneyAndOverlapsThreeAccounts() throws Exception {
        String report = Main.run();
        assertTrue(report.contains("mini-actor bank  parallelism=4  accounts=4  transfers=3  rejected=1"));
        assertTrue(report.contains("alice -> bob 60\n"));
        assertTrue(report.contains("cara -> dave 50\n"));
        assertTrue(report.contains("bob -> dave 30\n"));
        assertTrue(report.contains("rejected alice -> bob 1000\n"));
        assertTrue(report.contains("alice 100 -> 40\n"));
        assertTrue(report.contains("bob 100 -> 130\n"));
        assertTrue(report.contains("cara 100 -> 50\n"));
        assertTrue(report.contains("dave 100 -> 180\n"));
        assertTrue(report.contains("total 400 -> 400  conserved=true\n"));
        assertTrue(report.contains("workers=3\n"));
        assertTrue(report.contains("deadLetters=0\n"));
    }

    @Test
    void mainPrintsTheReport() throws Exception {
        PrintStream original = System.out;
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        System.setOut(new PrintStream(buffer, true, StandardCharsets.UTF_8));
        try {
            Main.main(new String[0]);
        } finally {
            System.setOut(original);
        }
        String text = buffer.toString(StandardCharsets.UTF_8);
        assertTrue(text.contains("conserved=true"));
        assertTrue(text.contains("workers=3"));
        assertTrue(text.contains("deadLetters=0"));
    }

    @Test
    void rejectsArguments() {
        assertThrows(IllegalArgumentException.class, () -> Main.main(new String[] {"4"}));
    }
}
