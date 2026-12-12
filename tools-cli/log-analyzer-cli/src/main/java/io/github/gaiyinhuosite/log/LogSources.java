package io.github.gaiyinhuosite.log;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.zip.GZIPInputStream;

/**
 * Reads log lines from files or stdin. A name that ends in {@code .gz} is wrapped in {@link
 * GZIPInputStream}. Stdin is not closed. Lines are delivered one at a time.
 */
public final class LogSources {

    private LogSources() {}

    @FunctionalInterface
    public interface LineConsumer {
        void accept(String line);
    }

    /**
     * With an empty file list, reads {@code stdin}. Otherwise reads each path in order. The path
     * {@code -} reads stdin at that position.
     */
    public static void forEachLine(List<String> files, InputStream stdin, LineConsumer consumer) throws IOException {
        if (files == null || files.isEmpty()) {
            readStdin(stdin, consumer);
            return;
        }
        for (String file : files) {
            if ("-".equals(file)) {
                readStdin(stdin, consumer);
            } else {
                readFile(file, consumer);
            }
        }
    }

    private static void readStdin(InputStream stdin, LineConsumer consumer) throws IOException {
        BufferedReader reader = new BufferedReader(new InputStreamReader(stdin, StandardCharsets.UTF_8));
        try {
            read(reader, consumer);
        } catch (IOException failure) {
            throw new IOException("failed to read stdin: " + detail(failure), failure);
        }
    }

    private static void readFile(String file, LineConsumer consumer) throws IOException {
        Path path = Path.of(file);
        try (InputStream in = open(path);
                BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            read(reader, consumer);
        } catch (IOException failure) {
            throw new IOException("failed to read " + file + ": " + detail(failure), failure);
        }
    }

    private static void read(BufferedReader reader, LineConsumer consumer) throws IOException {
        String line;
        while ((line = reader.readLine()) != null) {
            consumer.accept(line);
        }
    }

    private static InputStream open(Path path) throws IOException {
        InputStream raw = new BufferedInputStream(Files.newInputStream(path));
        if (!gzip(path)) {
            return raw;
        }
        try {
            return new GZIPInputStream(raw);
        } catch (IOException failure) {
            try {
                raw.close();
            } catch (IOException closed) {
                failure.addSuppressed(closed);
            }
            throw failure;
        }
    }

    private static boolean gzip(Path path) {
        Path name = path.getFileName();
        if (name == null) {
            return false;
        }
        return name.toString().toLowerCase(Locale.ROOT).endsWith(".gz");
    }

    private static String detail(IOException failure) {
        if (failure instanceof NoSuchFileException) {
            return "no such file";
        }
        String message = failure.getMessage();
        if (message == null || message.isBlank()) {
            return failure.getClass().getSimpleName();
        }
        return message;
    }
}
