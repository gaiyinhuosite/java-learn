package io.github.gaiyinhuosite.lsm;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Text snapshot of the durable file set. Writers replace it by moving {@code MANIFEST.tmp}
 * onto {@code MANIFEST}.
 *
 * <pre>
 * LSMMAN1
 * flushedSequence=3
 * nextFileId=2
 * sst=1
 * </pre>
 *
 * {@code sst} lines are oldest first. WAL records with a sequence below {@code flushedSequence}
 * are already in some SSTable and are skipped on replay. Records at or above it are still only
 * in the WAL. {@code nextFileId} is the next unused table id. Compaction must not advance
 * {@code flushedSequence}: the memtable may hold newer sequences that are not in any table.
 */
final class Manifest {

    final long flushedSequence;
    final long nextFileId;
    final List<Long> sstableIds;

    private Manifest(long flushedSequence, long nextFileId, List<Long> sstableIds) {
        if (flushedSequence < 1 || nextFileId < 1) {
            throw new IllegalArgumentException("manifest counters");
        }
        this.flushedSequence = flushedSequence;
        this.nextFileId = nextFileId;
        this.sstableIds = List.copyOf(sstableIds);
        Set<Long> seen = new HashSet<>();
        for (long id : this.sstableIds) {
            if (id <= 0 || id >= nextFileId || !seen.add(id)) {
                throw new IllegalArgumentException("sstable id " + id);
            }
        }
    }

    static Manifest empty() {
        return new Manifest(1, 1, List.of());
    }

    static Manifest of(long flushedSequence, long nextFileId, List<Long> sstableIds) {
        return new Manifest(flushedSequence, nextFileId, sstableIds);
    }

    static Manifest load(Path directory) throws IOException {
        Path path = directory.resolve("MANIFEST");
        if (Files.notExists(path)) {
            return empty();
        }
        List<String> lines = Files.readAllLines(path, StandardCharsets.UTF_8);
        if (lines.size() < 3 || !"LSMMAN1".equals(lines.get(0))) {
            throw new LsmException("bad manifest magic in " + path);
        }
        long flushedSequence = field(path, lines.get(1), "flushedSequence");
        long nextFileId = field(path, lines.get(2), "nextFileId");
        List<Long> ids = new ArrayList<>();
        for (int i = 3; i < lines.size(); i++) {
            ids.add(field(path, lines.get(i), "sst"));
        }
        try {
            return new Manifest(flushedSequence, nextFileId, ids);
        } catch (IllegalArgumentException failure) {
            throw new LsmException("bad manifest " + path, failure);
        }
    }

    static void store(Path directory, Manifest manifest) throws IOException {
        Path temporary = directory.resolve("MANIFEST.tmp");
        Path destination = directory.resolve("MANIFEST");
        StringBuilder text = new StringBuilder();
        text.append("LSMMAN1\n");
        text.append("flushedSequence=").append(manifest.flushedSequence).append('\n');
        text.append("nextFileId=").append(manifest.nextFileId).append('\n');
        for (long id : manifest.sstableIds) {
            text.append("sst=").append(id).append('\n');
        }
        Files.writeString(
                temporary,
                text.toString(),
                StandardCharsets.UTF_8,
                StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING,
                StandardOpenOption.WRITE);
        try (FileChannel channel = FileChannel.open(temporary, StandardOpenOption.WRITE)) {
            channel.force(true);
        }
        try {
            Files.move(
                    temporary,
                    destination,
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException unsupported) {
            Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static long field(Path path, String line, String name) {
        String prefix = name + "=";
        if (!line.startsWith(prefix) || line.length() == prefix.length()) {
            throw new LsmException("manifest field " + name + " in " + path);
        }
        try {
            return Long.parseLong(line.substring(prefix.length()));
        } catch (NumberFormatException failure) {
            throw new LsmException("manifest field " + name + " in " + path, failure);
        }
    }
}
