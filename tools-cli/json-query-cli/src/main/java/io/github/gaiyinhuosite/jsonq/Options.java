package io.github.gaiyinhuosite.jsonq;

import java.util.Objects;

/**
 * Validated command-line options. {@code query} is null when omitted, which selects the whole
 * document. {@code file} is {@code "-"} when the input is stdin.
 */
public record Options(
        String query,
        boolean raw,
        boolean pretty,
        int indent,
        boolean sortKeys,
        boolean count,
        boolean exitStatus,
        int maxDepth,
        String file) {

    public static final int DEFAULT_MAX_DEPTH = JsonParser.DEFAULT_MAX_DEPTH;
    public static final int DEFAULT_INDENT = 2;
    public static final int MAX_DEPTH_LIMIT = 4096;
    public static final int MAX_INDENT = 128;

    public Options {
        if (query != null && query.isEmpty()) {
            throw new IllegalArgumentException("query must not be empty");
        }
        if (indent < 0 || indent > MAX_INDENT) {
            throw new IllegalArgumentException("indent out of range");
        }
        if (maxDepth < 1 || maxDepth > MAX_DEPTH_LIMIT) {
            throw new IllegalArgumentException("maxDepth out of range");
        }
        Objects.requireNonNull(file, "file");
    }

    /** {@code file} is {@code "-"} when the caller asked to read stdin, including when no path was given. */
    public boolean readStdin() {
        return "-".equals(file);
    }
}
