package io.github.gaiyinhuosite.csv;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
    void selectFromSampleFile() throws Exception {
        Path file = copySample();
        Result result = run(new String[] {"select", "--columns", "name,city", file.toString()}, "");
        assertEquals(0, result.code);
        assertEquals("name,city\r\nAda,London\r\nLin,Shanghai\r\nBo,London\r\nCy,Paris\r\nDee,Paris\r\n", result.out);
    }

    @Test
    void whereSortAndGroupFromStdin() {
        String csv = """
                name,dept,age,salary,city
                Ada,eng,36,120,London
                Lin,eng,29,90,Shanghai
                Bo,sales,41,80,London
                """;
        Result where = run(new String[] {"where", "--filter", "age >= 36"}, csv);
        assertEquals(0, where.code);
        assertTrue(where.out.contains("Ada"));
        assertTrue(where.out.contains("Bo"));
        assertTrue(!where.out.contains("Lin"));

        Result sort = run(new String[] {"sort", "--by", "salary", "--numeric", "--desc"}, csv);
        assertEquals(0, sort.code);
        String[] lines = sort.out.split("\r\n");
        assertEquals("Ada,eng,36,120,London", lines[1]);

        Result group = run(new String[] {"group", "--by", "dept", "--count", "--avg", "salary"}, csv);
        assertEquals(0, group.code);
        assertTrue(group.out.contains("dept,count,avg_salary"));
        assertTrue(group.out.contains("eng,2,105"));
    }

    @Test
    void tableFormatAligns() {
        Result result = run(new String[] {"--format", "table", "select", "--columns", "name,age"}, """
                name,dept,age,salary,city
                Ada,eng,36,120,London
                """);
        assertEquals(0, result.code);
        assertTrue(result.out.contains("name  age"));
        assertTrue(result.out.contains("Ada   36"));
    }

    @Test
    void helpAndErrors() {
        Result help = run(new String[] {"--help"}, "");
        assertEquals(0, help.code);
        assertTrue(help.out.startsWith("Usage:"));

        Result missing = run(new String[] {"select"}, "a,b\n1,2\n");
        assertEquals(2, missing.code);
        assertTrue(missing.err.contains("select needs --columns"));

        Result parse = run(new String[] {"select", "--columns", "a"}, "\"abc");
        assertEquals(2, parse.code);
        assertTrue(parse.err.contains("unclosed"));
    }

    private Path copySample() throws Exception {
        Path file = temp.resolve("people.csv");
        Files.writeString(file, Files.readString(Path.of("samples/people.csv")));
        return file;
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
