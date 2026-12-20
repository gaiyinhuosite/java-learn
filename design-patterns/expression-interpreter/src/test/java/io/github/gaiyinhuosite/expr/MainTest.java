package io.github.gaiyinhuosite.expr;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class MainTest {

    @Test
    void evaluatesExpressionFromArguments() {
        Result result = run("--var", "x=4", "x * 3 + 1");
        assertEquals(0, result.code);
        assertEquals("13\n", result.out);
    }

    @Test
    void printShowsCanonicalForm() {
        Result result = run("--print", "1+2*3");
        assertEquals(0, result.code);
        assertEquals("(1 + (2 * 3))\n", result.out);
    }

    @Test
    void bothPrintsCanonicalThenValue() {
        Result result = run("--both", "1+2*3");
        assertEquals(0, result.code);
        assertEquals("(1 + (2 * 3))\n7\n", result.out);
    }

    @Test
    void demoRunsWhenNoExpressionIsGiven() {
        Result result = run();
        assertEquals(0, result.code);
        assertTrue(result.out.contains("canon"));
        assertTrue(result.out.contains("value true"));
    }

    @Test
    void helpGoesToStdout() {
        Result result = run("--help");
        assertEquals(0, result.code);
        assertTrue(result.out.startsWith("Usage:"));
        assertEquals("", result.err);
    }

    @Test
    void parseErrorExitsTwoAndShowsCaret() {
        Result result = run("1 +");
        assertEquals(2, result.code);
        assertTrue(result.err.contains("line 1, column 4"));
        assertTrue(result.err.contains("^"));
    }

    @Test
    void unknownOptionExitsTwo() {
        Result result = run("--nope", "1");
        assertEquals(2, result.code);
        assertTrue(result.err.contains("unknown option"));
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
