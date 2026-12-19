package io.github.gaiyinhuosite.regex;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class MainTest {

    @Test
    void printsLinesThatContainAMatch() {
        Result result = run(new String[] {"a.c"}, "abc\nzzz\naXc\n");
        assertEquals(0, result.code);
        assertEquals("abc\naXc\n", result.out);
    }

    @Test
    void fullMatchRequiresTheWholeLine() {
        Result result = run(new String[] {"--full", "a.c"}, "abc\nabcd\n");
        assertEquals(0, result.code);
        assertEquals("abc\n", result.out);
    }

    @Test
    void groupsArePrintedWhenAsked() {
        Result result = run(new String[] {"--groups", "(a+)(b+)"}, "xxaaabb\n");
        assertEquals(0, result.code);
        assertTrue(result.out.contains("xxaaabb"));
        assertTrue(result.out.contains("1: aaa"));
        assertTrue(result.out.contains("2: bb"));
    }

    @Test
    void badPatternExitsTwo() {
        Result result = run(new String[] {"(ab"}, "abc\n");
        assertEquals(2, result.code);
        assertTrue(result.err.contains("unclosed group"));
    }

    private static Result run(String[] args, String stdin) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        int code = Main.run(
                args,
                new ByteArrayInputStream(stdin.getBytes(StandardCharsets.UTF_8)),
                new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8));
        return new Result(code, out.toString(StandardCharsets.UTF_8), err.toString(StandardCharsets.UTF_8));
    }

    private record Result(int code, String out, String err) {}
}
