package io.github.gaiyinhuosite.jsonq;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MainTest {

    @TempDir
    Path temp;

    @Test
    void helpGoesToStdoutAndIgnoresTheRest() {
        Result help = run(new String[] {"--help", "--query", "not a path", "missing.json"}, "");
        assertEquals(0, help.code);
        assertTrue(help.out.startsWith("Usage: json-query"));
        assertTrue(help.out.contains("--query"));
        assertTrue(help.out.contains("--raw"));
        assertTrue(help.out.contains("--pretty"));
        assertTrue(help.out.contains("--compact"));
        assertTrue(help.out.contains("--indent"));
        assertTrue(help.out.contains("--sort-keys"));
        assertTrue(help.out.contains("--count"));
        assertTrue(help.out.contains("--exit-status"));
        assertTrue(help.out.contains("--max-depth"));
        assertTrue(help.out.contains(String.valueOf(Options.DEFAULT_MAX_DEPTH)));
        assertTrue(help.out.contains("Exit codes:"));
        assertEquals("", help.err);

        Result shortHelp = run(new String[] {"-h"}, "");
        assertEquals(0, shortHelp.code);
        assertEquals(help.out, shortHelp.out);
    }

    @Test
    void badArgumentsExit2AndPrintUsageOnStderr() {
        Result missing = run(new String[] {"--query"}, "");
        assertEquals(2, missing.code);
        assertEquals("", missing.out);
        assertTrue(missing.err.contains("error: missing value for --query"));
        assertTrue(missing.err.contains("Usage:"));

        Result unknown = run(new String[] {"--nope"}, "");
        assertEquals(2, unknown.code);
        assertTrue(unknown.err.contains("error: unknown option: --nope"));

        Result both = run(new String[] {"--pretty", "--compact"}, "{}");
        assertEquals(2, both.code);
        assertTrue(both.err.contains("error: --pretty and --compact are mutually exclusive"));

        Result indent = run(new String[] {"--compact", "--indent", "2"}, "{}");
        assertEquals(2, indent.code);
        assertTrue(indent.err.contains("error: --indent cannot be combined with --compact"));

        Result badIndent = run(new String[] {"--indent", "-1"}, "{}");
        assertEquals(2, badIndent.code);
        assertTrue(badIndent.err.contains("error: bad --indent: -1"));

        Result deep = run(new String[] {"--max-depth", "0"}, "{}");
        assertEquals(2, deep.code);
        assertTrue(deep.err.contains("error: bad --max-depth: 0"));

        Result files = run(new String[] {"a.json", "b.json"}, "");
        assertEquals(2, files.code);
        assertTrue(files.err.contains("error: too many files"));

        Result duplicate = run(new String[] {"--raw", "-r"}, "{}");
        assertEquals(2, duplicate.code);
        assertTrue(duplicate.err.contains("error: duplicate option: --raw"));

        Result flagValue = run(new String[] {"--pretty=true"}, "{}");
        assertEquals(2, flagValue.code);
        assertTrue(flagValue.err.contains("error: --pretty does not take a value"));

        Result empty = run(new String[] {"--query="}, "{}");
        assertEquals(2, empty.code);
        assertTrue(empty.err.contains("error: missing value for --query"));
    }

    @Test
    void syntaxAndIoErrorsExit2WithoutUsage() throws Exception {
        Result json = run(new String[] {}, "[1,]");
        assertEquals(2, json.code);
        assertEquals("", json.out);
        assertEquals("error: 1:4: trailing comma\n", json.err);
        assertFalse(json.err.contains("Usage:"));

        Result query = run(new String[] {"--query", "$."}, "1");
        assertEquals(2, query.code);
        assertEquals("error: 1:3: expected name or '*'\n", query.err);

        Result missing = run(new String[] {"samples/no-such.json"}, "");
        assertEquals(2, missing.code);
        assertEquals("", missing.out);
        assertTrue(missing.err.contains("error: failed to read samples/no-such.json"));
        assertTrue(missing.err.contains("no such file"));
        assertFalse(missing.err.contains("Usage:"));

        Result depth = run(new String[] {"--max-depth", "1"}, "{\"a\":{\"b\":1}}");
        assertEquals(2, depth.code);
        assertTrue(depth.err.contains("error: 1:6: maximum nesting depth 1 exceeded"));

        Path directory = Files.createDirectory(temp.resolve("dir"));
        Result notFile = run(new String[] {directory.toString()}, "");
        assertEquals(2, notFile.code);
        assertTrue(notFile.err.contains("failed to read"));
    }

    @Test
    void fileStdinAndEndOfOptions() throws Exception {
        Path file = temp.resolve("doc.json");
        Files.writeString(file, "{\"name\":\"文件\"}\n");
        Result fromFile = run(new String[] {"--query", "$.name", "--raw", file.toString()}, "not json");
        assertEquals(0, fromFile.code);
        assertEquals("", fromFile.err);
        assertEquals("文件\n", fromFile.out);

        Result stdin = run(new String[] {"-q", "$.name", "-r", "-"}, "{\"name\":\"ada\"}");
        assertEquals(0, stdin.code);
        assertEquals("ada\n", stdin.out);

        Result implicit = run(new String[] {"--compact"}, " { \"a\" : 1 } ");
        assertEquals(0, implicit.code);
        assertEquals("{\"a\":1}\n", implicit.out);

        Result dashed = run(new String[] {"--", "--pretty"}, "");
        assertEquals(2, dashed.code);
        assertTrue(dashed.err.contains("failed to read --pretty"));
    }

    @Test
    void formatsQueriesCountsAndExitStatus() {
        String json = "{\"b\":1,\"a\":[\"x\",{\"c\":2}]}";
        Result pretty = run(new String[] {"--pretty", "--sort-keys", "--indent", "2"}, json);
        assertEquals(0, pretty.code);
        assertEquals("""
                {
                  "a": [
                    "x",
                    {
                      "c": 2
                    }
                  ],
                  "b": 1
                }
                """, pretty.out);

        Result raw = run(new String[] {"--query", "$.a[*]", "--raw"}, json);
        assertEquals("x\n{\"c\":2}\n", raw.out);

        Result count = run(new String[] {"--count", "--query", "$.a[*]"}, json);
        assertEquals(0, count.code);
        assertEquals("2\n", count.out);

        Result empty = run(new String[] {"--query", "$.missing", "--exit-status"}, json);
        assertEquals(1, empty.code);
        assertEquals("", empty.out);
        assertEquals("", empty.err);

        Result countedEmpty = run(new String[] {"--count", "--query", "$.missing", "-e"}, json);
        assertEquals(1, countedEmpty.code);
        assertEquals("0\n", countedEmpty.out);

        Result present = run(new String[] {"--exit-status", "--query", "$.b"}, json);
        assertEquals(0, present.code);
        assertEquals("1\n", present.out);

        Result whole = run(new String[] {"-e"}, "null");
        assertEquals(0, whole.code);
        assertEquals("null\n", whole.out);

        Result newline = run(new String[] {"--raw"}, "\"a\\nb\"");
        assertEquals("a\nb\n", newline.out);
    }

    @Test
    void sampleFileAnswersTheStoreQueries() {
        Result authors = run(new String[] {"--query", "$..author", "--raw", "samples/store.json"}, "");
        assertEquals(0, authors.code);
        assertEquals("", authors.err);
        assertEquals("""
                Nigel Rees
                Evelyn Waugh
                Herman Melville
                J. R. R. Tolkien
                """, authors.out);

        Result titles = run(
                new String[] {"--query", "$.store.book[?(@.price > 10 && @.active == true)].title", "--raw", "samples/store.json"},
                "");
        assertEquals(0, titles.code);
        assertEquals("""
                Sword of Honour
                The Lord of the Rings
                """, titles.out);

        Result books = run(new String[] {"--count", "--query", "$.store.book[*]", "samples/store.json"}, "");
        assertEquals("4\n", books.out);

        Result numbers = run(new String[] {"samples/numbers.json"}, "");
        assertEquals("{\"zero\":0,\"negZero\":-0,\"fraction\":1.50,\"exponent\":1e+2,\"big\":100000000000000000000}\n", numbers.out);

        Result greeting = run(new String[] {"--raw", "--query", "$.greeting", "samples/unicode.json"}, "");
        assertEquals("你好\n", greeting.out);
        Result emoji = run(new String[] {"-r", "-q", "$.escaped", "samples/unicode.json"}, "");
        assertEquals("A😀\n", emoji.out);
    }

    private static Result run(String[] args, String stdin) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        PrintStream stdout = new PrintStream(out, true, StandardCharsets.UTF_8);
        PrintStream stderr = new PrintStream(err, true, StandardCharsets.UTF_8);
        int code = Main.run(
                args,
                new ByteArrayInputStream(stdin.getBytes(StandardCharsets.UTF_8)),
                stdout,
                stderr);
        stdout.flush();
        stderr.flush();
        return new Result(code, out.toString(StandardCharsets.UTF_8), err.toString(StandardCharsets.UTF_8));
    }

    private record Result(int code, String out, String err) {}
}
