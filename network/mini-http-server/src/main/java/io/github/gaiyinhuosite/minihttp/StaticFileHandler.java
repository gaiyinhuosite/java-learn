package io.github.gaiyinhuosite.minihttp;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Serves files from one directory. A segment of {@code .} or {@code ..}, an encoded slash, or a
 * symlink that resolves outside the directory is rejected with 403 before any bytes are sent.
 */
public final class StaticFileHandler implements Handler {

    static final int MAX_FILE_BYTES = 2 * 1024 * 1024;

    private final Path root;
    private final String prefix;

    public StaticFileHandler(Path directory, String urlPrefix) {
        Objects.requireNonNull(directory, "directory");
        Objects.requireNonNull(urlPrefix, "urlPrefix");
        if (!urlPrefix.startsWith("/") || urlPrefix.endsWith("/") || urlPrefix.equals("/")) {
            throw new IllegalArgumentException("urlPrefix");
        }
        try {
            Path absolute = directory.toAbsolutePath().normalize();
            if (!Files.isDirectory(absolute)) {
                throw new IllegalArgumentException("directory");
            }
            this.root = absolute.toRealPath();
        } catch (IOException ex) {
            throw new IllegalArgumentException("directory", ex);
        }
        this.prefix = urlPrefix;
    }

    @Override
    public void handle(Exchange exchange) throws IOException {
        String relative = relative(exchange.request().path());
        if (relative == null) {
            exchange.response().status(404).text("not found");
            return;
        }
        if (unsafe(relative)) {
            exchange.response().status(403).text("forbidden");
            return;
        }
        Path file = relative.isEmpty() ? root.resolve("index.html") : resolve(relative);
        if (file == null) {
            exchange.response().status(403).text("forbidden");
            return;
        }
        if (Files.isDirectory(file)) {
            file = file.resolve("index.html").normalize();
            if (!file.startsWith(root)) {
                exchange.response().status(403).text("forbidden");
                return;
            }
        }
        if (!Files.isRegularFile(file)) {
            exchange.response().status(404).text("not found");
            return;
        }
        final Path real;
        try {
            real = file.toRealPath();
        } catch (NoSuchFileException ex) {
            exchange.response().status(404).text("not found");
            return;
        }
        if (!real.startsWith(root)) {
            exchange.response().status(403).text("forbidden");
            return;
        }
        byte[] data;
        try (InputStream in = Files.newInputStream(real)) {
            data = in.readNBytes(MAX_FILE_BYTES + 1);
        }
        if (data.length > MAX_FILE_BYTES) {
            exchange.response().status(413).text("file too large");
            return;
        }
        String name = real.getFileName() == null ? "file" : real.getFileName().toString();
        exchange.response().status(200).contentType(MimeTypes.of(name)).body(data);
    }

    private String relative(String path) {
        if (path.equals(prefix)) {
            return "";
        }
        String marker = prefix + "/";
        if (!path.startsWith(marker)) {
            return null;
        }
        return path.substring(marker.length());
    }

    private static boolean unsafe(String relative) {
        if (relative.indexOf('\\') >= 0 || relative.indexOf('\0') >= 0) {
            return true;
        }
        if (relative.isEmpty()) {
            return false;
        }
        String[] segments = relative.split("/", -1);
        for (String segment : segments) {
            if (segment.isEmpty() || segment.equals(".") || segment.equals("..")) {
                return true;
            }
        }
        return false;
    }

    private Path resolve(String relative) {
        Path candidate = root;
        String[] segments = relative.split("/", -1);
        for (String segment : segments) {
            candidate = candidate.resolve(segment);
        }
        candidate = candidate.normalize();
        if (!candidate.startsWith(root)) {
            return null;
        }
        return candidate;
    }
}
