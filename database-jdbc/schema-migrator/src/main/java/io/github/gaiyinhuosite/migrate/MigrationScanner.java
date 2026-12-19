package io.github.gaiyinhuosite.migrate;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.FileSystem;
import java.nio.file.FileSystemAlreadyExistsException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Finds {@code V<version>__<description>.sql} files in a directory or on the classpath. */
public final class MigrationScanner {

    static final Pattern FILE = Pattern.compile("^V([1-9][0-9]*)__([A-Za-z0-9_]+)\\.sql$");

    private MigrationScanner() {}

    public static List<Migration> fromDirectory(Path directory) {
        if (!Files.isDirectory(directory)) {
            throw new MigrationException("not a directory: " + directory);
        }
        List<Migration> found = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(directory)) {
            for (Path path : stream) {
                if (!Files.isRegularFile(path)) {
                    continue;
                }
                String name = path.getFileName().toString();
                Matcher matcher = FILE.matcher(name);
                if (!matcher.matches()) {
                    continue;
                }
                String sql = Files.readString(path, StandardCharsets.UTF_8);
                found.add(toMigration(matcher, name, sql));
            }
        } catch (IOException failure) {
            throw new MigrationException("cannot read " + directory, failure);
        }
        return ordered(found);
    }

    public static List<Migration> fromClasspath(ClassLoader loader, String location) {
        String prefix = location.endsWith("/") ? location : location + "/";
        if (prefix.startsWith("/")) {
            prefix = prefix.substring(1);
        }
        Map<String, Migration> byName = new HashMap<>();
        try {
            Enumeration<URL> roots = loader.getResources(prefix);
            while (roots.hasMoreElements()) {
                URL root = roots.nextElement();
                collect(root, prefix, byName);
            }
        } catch (IOException failure) {
            throw new MigrationException("cannot scan classpath " + location, failure);
        }
        return ordered(new ArrayList<>(byName.values()));
    }

    private static void collect(URL root, String prefix, Map<String, Migration> byName) throws IOException {
        try {
            URI uri = root.toURI();
            if ("file".equals(uri.getScheme())) {
                Path dir = Path.of(uri);
                try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir)) {
                    for (Path path : stream) {
                        addFile(path.getFileName().toString(), Files.readString(path, StandardCharsets.UTF_8), byName);
                    }
                }
                return;
            }
            if ("jar".equals(uri.getScheme())) {
                String[] parts = uri.toString().split("!", 2);
                URI jarUri = URI.create(parts[0]);
                FileSystem fs;
                boolean close = false;
                try {
                    fs = FileSystems.newFileSystem(jarUri, Map.of());
                    close = true;
                } catch (FileSystemAlreadyExistsException exists) {
                    fs = FileSystems.getFileSystem(jarUri);
                }
                try {
                    Path dir = fs.getPath(parts[1]);
                    try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir)) {
                        for (Path path : stream) {
                            addFile(path.getFileName().toString(), Files.readString(path, StandardCharsets.UTF_8), byName);
                        }
                    }
                } finally {
                    if (close) {
                        fs.close();
                    }
                }
                return;
            }
            throw new MigrationException("unsupported classpath URL " + root);
        } catch (URISyntaxException failure) {
            throw new MigrationException("bad classpath URL " + root, failure);
        }
    }

    private static void addFile(String name, String sql, Map<String, Migration> byName) {
        Matcher matcher = FILE.matcher(name);
        if (!matcher.matches()) {
            return;
        }
        Migration migration = toMigration(matcher, name, sql);
        Migration previous = byName.putIfAbsent(name, migration);
        if (previous != null && !previous.checksum().equals(migration.checksum())) {
            throw new MigrationException("duplicate migration " + name + " with different contents");
        }
    }

    private static Migration toMigration(Matcher matcher, String name, String sql) {
        int version = Integer.parseInt(matcher.group(1));
        String description = matcher.group(2).replace('_', ' ');
        return new Migration(version, description, name, sql, Checksums.sha256(sql));
    }

    static List<Migration> ordered(List<Migration> found) {
        found.sort(Comparator.comparingInt(Migration::version).thenComparing(Migration::script));
        Map<Integer, String> versions = new HashMap<>();
        for (Migration migration : found) {
            String previous = versions.put(migration.version(), migration.script());
            if (previous != null) {
                throw new MigrationException(
                        "duplicate version " + migration.version() + ": " + previous + " and " + migration.script());
            }
        }
        if (!found.isEmpty()) {
            int expected = 1;
            for (Migration migration : found) {
                if (migration.version() != expected) {
                    throw new MigrationException(
                            "missing version " + expected + " before " + migration.script());
                }
                expected++;
            }
        }
        return List.copyOf(found);
    }

    static String readResource(ClassLoader loader, String path) {
        try (InputStream in = loader.getResourceAsStream(path)) {
            if (in == null) {
                throw new MigrationException("missing resource " + path);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException failure) {
            throw new MigrationException("cannot read " + path, failure);
        }
    }
}
