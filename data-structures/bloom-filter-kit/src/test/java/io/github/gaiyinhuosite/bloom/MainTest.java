package io.github.gaiyinhuosite.bloom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class MainTest {

    @Test
    void reportShowsTheFootprintAndTheSketchErrors() {
        String report = Main.report();
        assertTrue(report.startsWith("== bloom ==\n"));
        assertTrue(report.contains("== counting ==\n"));
        assertTrue(report.contains("== hyperloglog ==\n"));
        assertTrue(report.contains("== count-min ==\n"));
        assertEquals("0", value(report, "falseNegatives"));
        assertEquals("0", value(report, "keptFalseNegatives"));
        assertEquals("0", value(report, "underestimates"));
        assertEquals("0", value(report, "missedHeavyHitters"));
        assertTrue(Integer.parseInt(value(report, "payloadBytes")) > 0);
        assertTrue(Long.parseLong(value(report, "hashSetEstimatedBytes"))
                > Long.parseLong(first(report, "payloadBytes")));
        double empirical = Double.parseDouble(value(report, "empiricalRate"));
        double expected = Double.parseDouble(value(report, "expectedRate"));
        assertTrue(empirical < expected * 2.0d, report);
        double hllError = Double.parseDouble(value(report, "relativeError"));
        double mergedError = Double.parseDouble(value(report, "mergedRelativeError"));
        double standard = Double.parseDouble(value(report, "standardError"));
        assertTrue(hllError <= 5.0d * standard, report);
        assertTrue(mergedError <= 5.0d * standard, report);
        assertTrue(Integer.parseInt(value(report, "reportedHeavyHitters"))
                >= Integer.parseInt(value(report, "trueHeavyHitters")));
        assertTrue(report.contains("heavy key="));
    }

    @Test
    void mainPrintsTheReportAndRejectsArguments() throws Exception {
        PrintStream original = System.out;
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        System.setOut(new PrintStream(buffer, true, StandardCharsets.UTF_8));
        try {
            Main.main(new String[0]);
        } finally {
            System.setOut(original);
        }
        assertEquals(Main.report(), buffer.toString(StandardCharsets.UTF_8));
        assertThrows(IllegalArgumentException.class, () -> Main.main(new String[] {"extra"}));
    }

    private static String value(String report, String name) {
        return first(report, name);
    }

    private static String first(String report, String name) {
        Matcher matcher = Pattern.compile("(?m)^" + name + "=(.+)$").matcher(report);
        assertTrue(matcher.find(), name);
        return matcher.group(1);
    }
}
