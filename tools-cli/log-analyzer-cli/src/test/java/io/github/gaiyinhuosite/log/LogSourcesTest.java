package io.github.gaiyinhuosite.log;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LogSourcesTest {

    @Test
    void readsGzipAndPlainWithoutAlsoReadingStdin(@TempDir Path dir) throws Exception {
        Path gzip = dir.resolve("A.LOG.GZ");
        try (OutputStream out = new GZIPOutputStream(Files.newOutputStream(gzip))) {
            out.write("2026-12-12T00:00:00Z INFO GET /health 200 4\n".getBytes(StandardCharsets.UTF_8));
            out.write("not a log\n".getBytes(StandardCharsets.UTF_8));
            out.write("\n".getBytes(StandardCharsets.UTF_8));
        }
        Path plain = dir.resolve("b.txt");
        Files.writeString(plain, "2026-12-12T00:00:01Z INFO GET /health 200 6\n");
        byte[] secret = "2026-12-12T00:00:02Z INFO GET /secret 200 1\n".getBytes(StandardCharsets.UTF_8);
        InputStream stdin = new ByteArrayInputStream(secret);
        Analyzer analyzer = new Analyzer(RecordFilter.all());
        LogSources.forEachLine(List.of(gzip.toString(), plain.toString()), stdin, analyzer::accept);
        Report report = analyzer.report(5);
        assertEquals(2, report.requests());
        assertEquals(1, report.badLines());
        assertEquals(0, report.filtered());
        assertEquals(5.0, report.endpoints().get(0).avgMs(), 0.0);
        assertEquals("/health", report.endpoints().get(0).path());
        assertEquals(secret.length, stdin.available());
    }

    @Test
    void readsStdinWhenNoFilesAreGiven() throws Exception {
        InputStream stdin = new ByteArrayInputStream(
                "2026-12-12T00:00:00Z INFO GET /health 200 4\n\n".getBytes(StandardCharsets.UTF_8));
        Analyzer analyzer = new Analyzer(RecordFilter.all());
        LogSources.forEachLine(List.of(), stdin, analyzer::accept);
        Report report = analyzer.report(5);
        assertEquals(1, report.requests());
        assertEquals(0, report.badLines());
    }

    @Test
    void dashReadsStdinAndACorruptGzipFails(@TempDir Path dir) throws Exception {
        InputStream stdin = new ByteArrayInputStream(
                "2026-12-12T00:00:00Z INFO GET /health 200 4\n".getBytes(StandardCharsets.UTF_8));
        Analyzer analyzer = new Analyzer(RecordFilter.all());
        LogSources.forEachLine(List.of("-"), stdin, analyzer::accept);
        assertEquals(1, analyzer.report(5).requests());

        Path bad = dir.resolve("bad.gz");
        Files.writeString(bad, "not gzip");
        IOException failure = assertThrows(IOException.class, () -> LogSources.forEachLine(
                List.of(bad.toString()), InputStream.nullInputStream(), line -> { }));
        assertTrue(failure.getMessage().contains("failed to read"));
        assertTrue(failure.getMessage().contains("bad.gz"));
        assertFalse(failure.getMessage().isBlank());
    }

    @Test
    void missingFileNamesItself(@TempDir Path dir) {
        Path missing = dir.resolve("missing.log");
        IOException failure = assertThrows(IOException.class, () -> LogSources.forEachLine(
                List.of(missing.toString()), InputStream.nullInputStream(), line -> { }));
        assertTrue(failure.getMessage().contains("failed to read"));
        assertTrue(failure.getMessage().contains("no such file"));
        assertTrue(failure.getMessage().contains("missing.log"));
    }
}
