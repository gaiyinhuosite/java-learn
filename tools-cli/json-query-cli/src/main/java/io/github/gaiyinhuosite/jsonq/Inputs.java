package io.github.gaiyinhuosite.jsonq;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;

/** Reads one UTF-8 document from a file or from stdin. Stdin is not closed. */
public final class Inputs {

    private Inputs() {}

    public static String read(String file, InputStream stdin) throws IOException {
        if ("-".equals(file)) {
            try {
                return new String(stdin.readAllBytes(), StandardCharsets.UTF_8);
            } catch (IOException failure) {
                throw new IOException("failed to read stdin: " + detail(failure), failure);
            }
        }
        try {
            return Files.readString(Path.of(file), StandardCharsets.UTF_8);
        } catch (IOException failure) {
            throw new IOException("failed to read " + file + ": " + detail(failure), failure);
        }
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
