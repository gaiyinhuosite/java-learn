package io.github.gaiyinhuosite.skiplistmap;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class MainTest {

    @Test
    void rejectsArguments() {
        assertThrows(IllegalArgumentException.class, () -> Main.main(new String[] {"extra"}));
    }

    @Test
    void mainPrintsLevelsRangeComparisonAndConcurrentInserts() throws Exception {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        PrintStream captured = new PrintStream(buffer, true, StandardCharsets.UTF_8);
        PrintStream original = System.out;
        System.setOut(captured);
        try {
            Main.main(new String[0]);
        } finally {
            System.setOut(original);
            captured.close();
        }
        String text = buffer.toString(StandardCharsets.UTF_8);
        assertTrue(text.contains("structure seed=42 size=16"), text);
        assertTrue(text.contains("L1: HEAD -> 1 -> 2 -> 3 -> 4 -> 5 -> 6 -> 7 -> 8 -> 9 -> 10 -> 11 -> 12 -> 13 -> 14 -> 15 -> 16\n"), text);
        assertTrue(text.contains("stats size=16"), text);
        assertTrue(text.contains("floor(0) null"), text);
        assertTrue(text.contains("ceiling(17) null"), text);
        assertTrue(text.contains("lower(1) null"), text);
        assertTrue(text.contains("higher(16) null"), text);
        assertTrue(text.contains("subMap [4, 8)\n4=v4\n5=v5\n6=v6\n7=v7\n"), text);
        assertTrue(text.contains("subMap (4, 8]\n5=v5\n6=v6\n7=v7\n8=v8\n"), text);
        assertTrue(text.contains("compare keys=20000 warmup=2000 range=[5000, 15000) hits=10000"), text);
        assertTrue(text.contains("skip put "), text);
        assertTrue(text.contains("tree put "), text);
        assertTrue(text.contains("skip get "), text);
        assertTrue(text.contains("tree get "), text);
        assertTrue(text.contains("skip subMap "), text);
        assertTrue(text.contains("tree subMap "), text);
        assertTrue(text.contains("hits=10000"), text);
        assertTrue(text.contains("concurrent writers=4 keysEach=100 size=400 get(0)=v0 get(399)=v399"), text);
    }
}
