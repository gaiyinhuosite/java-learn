package io.github.gaiyinhuosite.lsm;

import java.io.Closeable;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Stream;

/**
 * LSM-tree key-value store.
 *
 * <p>Every {@link #put} and {@link #delete} is appended to the WAL and fsynced before it touches
 * the memtable. {@link #flush} writes that memtable to a new SSTable, publishes it in
 * {@code MANIFEST}, then truncates the WAL. {@link #close} does not flush. Opening the same
 * directory replays whatever the WAL still has.
 *
 * <p>A read looks at the memtable, then SSTables from newest to oldest. The Bloom filter drops
 * files that cannot contain the key; the sparse index binary-searches the rest down to one data
 * block. A tombstone is a newer version, so it hides older values. {@link #get} returns null
 * both when the key was never written and when a tombstone is the newest version.
 *
 * <p>{@link #scan} returns the half-open range {@code [fromInclusive, toExclusive)} in unsigned
 * byte order. A null bound is unbounded. Keys and values passed in and returned are copied.
 *
 * <p>Calls on one store take a lock and run one at a time. Two stores must not open the same
 * directory.
 */
public final class LsmStore implements AutoCloseable {

    private static final int MAX_KEY_BYTES = 1 << 20;
    private static final int MAX_VALUE_BYTES = 8 << 20;
    private static final Set<String> OPEN = ConcurrentHashMap.newKeySet();

    private final Path directory;
    private final String openKey;
    private final Options options;
    private final ReentrantLock lock = new ReentrantLock();
    private final MemTable mem = new MemTable();
    private final List<SSTableReader> tables = new ArrayList<>();
    private final List<Long> tableIds = new ArrayList<>();
    private final Wal wal;
    private final FileChannel lockChannel;
    private final FileLock fileLock;

    private long nextSequence;
    private long flushedSequence;
    private long nextFileId;
    private long bloomRejections;
    private boolean closed;

    private LsmStore(Path directory, Options options) throws IOException {
        this.options = options;
        Files.createDirectories(directory);
        this.directory = directory.toRealPath();
        this.openKey = this.directory.toString();
        if (!OPEN.add(openKey)) {
            throw new LsmException("store already open: " + directory);
        }

        FileChannel acquiredLockChannel = null;
        FileLock acquiredLock = null;
        Wal acquiredWal = null;
        List<SSTableReader> acquiredTables = new ArrayList<>();
        boolean published = false;
        try {
            acquiredLockChannel = FileChannel.open(
                    this.directory.resolve("LOCK"),
                    StandardOpenOption.CREATE,
                    StandardOpenOption.WRITE);
            try {
                acquiredLock = acquiredLockChannel.tryLock();
            } catch (OverlappingFileLockException already) {
                throw new LsmException("store already open: " + directory, already);
            }
            if (acquiredLock == null) {
                throw new LsmException("store already open: " + directory);
            }
            Manifest loaded = Manifest.load(this.directory);
            deleteStrayFiles(this.directory, loaded);
            for (long id : loaded.sstableIds) {
                acquiredTables.add(SSTableReader.open(sstPath(this.directory, id)));
            }
            acquiredWal = new Wal(this.directory.resolve("WAL"));
            List<Wal.Record> replay = acquiredWal.recover();
            long sequence = loaded.flushedSequence;
            for (Wal.Record record : replay) {
                if (record.sequence() < loaded.flushedSequence) {
                    continue;
                }
                mem.apply(record.sequence(), record.key(), record.value());
                sequence = Math.max(sequence, record.sequence() + 1);
            }
            this.lockChannel = acquiredLockChannel;
            this.fileLock = acquiredLock;
            this.wal = acquiredWal;
            this.tables.addAll(acquiredTables);
            this.tableIds.addAll(loaded.sstableIds);
            this.flushedSequence = loaded.flushedSequence;
            this.nextSequence = sequence;
            this.nextFileId = loaded.nextFileId;
            published = true;
        } catch (Throwable failure) {
            if (!published) {
                for (SSTableReader reader : acquiredTables) {
                    suppressClose(failure, reader);
                }
                if (acquiredWal != null) {
                    suppressClose(failure, acquiredWal);
                }
                if (acquiredLock != null) {
                    try {
                        acquiredLock.release();
                    } catch (IOException closeFailure) {
                        failure.addSuppressed(closeFailure);
                    }
                }
                if (acquiredLockChannel != null) {
                    suppressClose(failure, acquiredLockChannel);
                }
            }
            OPEN.remove(openKey);
            if (failure instanceof IOException ioFailure) {
                throw ioFailure;
            }
            if (failure instanceof RuntimeException runtime) {
                throw runtime;
            }
            if (failure instanceof Error error) {
                throw error;
            }
            throw new LsmException("open failed: " + directory, failure);
        }
    }

    /** Opens or creates a store in {@code directory}. */
    public static LsmStore open(Path directory) {
        return open(directory, Options.DEFAULT);
    }

    public static LsmStore open(Path directory, Options options) {
        Objects.requireNonNull(directory, "directory");
        Objects.requireNonNull(options, "options");
        try {
            return new LsmStore(directory, options);
        } catch (IOException failure) {
            throw new LsmException("open failed: " + directory, failure);
        }
    }

    public void put(byte[] key, byte[] value) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(value, "value");
        mutate(false, Bytes.copy(key), Bytes.copy(value));
    }

    public void delete(byte[] key) {
        Objects.requireNonNull(key, "key");
        mutate(true, Bytes.copy(key), null);
    }

    public byte[] get(byte[] key) {
        Objects.requireNonNull(key, "key");
        byte[] probe = Bytes.copy(key);
        lock.lock();
        try {
            ensureOpen();
            MemTable.Value hit = mem.get(probe);
            if (hit != null) {
                return hit.value == null ? null : Bytes.copy(hit.value);
            }
            for (int i = tables.size() - 1; i >= 0; i--) {
                SSTableReader table = tables.get(i);
                if (!table.mightContain(probe)) {
                    bloomRejections++;
                    continue;
                }
                SSTableReader.Lookup found = table.lookup(probe);
                if (found == null) {
                    continue;
                }
                return found.value() == null ? null : Bytes.copy(found.value());
            }
            return null;
        } finally {
            lock.unlock();
        }
    }

    public List<Entry> scan(byte[] fromInclusive, byte[] toExclusive) {
        byte[] from = fromInclusive == null ? null : Bytes.copy(fromInclusive);
        byte[] to = toExclusive == null ? null : Bytes.copy(toExclusive);
        lock.lock();
        try {
            ensureOpen();
            if (from != null && to != null && Bytes.compare(from, to) >= 0) {
                return List.of();
            }
            List<VersionMerge.ScanCursor> cursors = new ArrayList<>(tables.size() + 1);
            cursors.add(mem.cursor(from, to));
            for (SSTableReader table : tables) {
                cursors.add(table.cursor(from, to));
            }
            List<SstEntry> merged = VersionMerge.merge(cursors);
            List<Entry> entries = new ArrayList<>(merged.size());
            for (SstEntry entry : merged) {
                entries.add(new Entry(entry.key(), entry.value()));
            }
            return entries;
        } finally {
            lock.unlock();
        }
    }

    /** Writes the memtable to a new SSTable. An empty memtable does nothing. */
    public void flush() {
        lock.lock();
        try {
            ensureOpen();
            flushLocked();
        } finally {
            lock.unlock();
        }
    }

    /**
     * Merges every SSTable into one, drops tombstones, and deletes the inputs after the new
     * manifest is in place. The memtable and the WAL are left alone, so a delete that has not
     * been flushed still hides the compacted value.
     */
    public void compact() {
        lock.lock();
        try {
            ensureOpen();
            compactLocked();
        } finally {
            lock.unlock();
        }
    }

    public int sstableCount() {
        lock.lock();
        try {
            ensureOpen();
            return tables.size();
        } finally {
            lock.unlock();
        }
    }

    long memTableBytes() {
        lock.lock();
        try {
            ensureOpen();
            return mem.approximateBytes();
        } finally {
            lock.unlock();
        }
    }

    long bloomRejections() {
        lock.lock();
        try {
            ensureOpen();
            return bloomRejections;
        } finally {
            lock.unlock();
        }
    }

    @Override
    public void close() {
        lock.lock();
        try {
            if (closed) {
                return;
            }
            closed = true;
            LsmException failure = null;
            for (SSTableReader table : tables) {
                failure = closeOne(failure, table);
            }
            tables.clear();
            failure = closeOne(failure, wal);
            try {
                fileLock.release();
            } catch (IOException closeFailure) {
                failure = accumulate(failure, closeFailure);
            }
            failure = closeOne(failure, lockChannel);
            OPEN.remove(openKey);
            if (failure != null) {
                throw failure;
            }
        } finally {
            lock.unlock();
        }
    }

    private void mutate(boolean tombstone, byte[] key, byte[] value) {
        if (key.length > MAX_KEY_BYTES) {
            throw new IllegalArgumentException("key is larger than 1 MiB");
        }
        if (value != null && value.length > MAX_VALUE_BYTES) {
            throw new IllegalArgumentException("value is larger than 8 MiB");
        }
        lock.lock();
        try {
            ensureOpen();
            if (nextSequence == Long.MAX_VALUE) {
                throw new LsmException("sequence exhausted");
            }
            long sequence = nextSequence;
            try {
                if (tombstone) {
                    wal.appendDelete(sequence, key);
                } else {
                    wal.appendPut(sequence, key, value);
                }
            } catch (IOException failure) {
                throw new LsmException("wal append failed", failure);
            }
            nextSequence = sequence + 1;
            mem.apply(sequence, key, value);
            if (mem.approximateBytes() >= options.memTableFlushBytes()) {
                flushLocked();
            }
        } finally {
            lock.unlock();
        }
    }

    private void flushLocked() {
        if (mem.isEmpty()) {
            return;
        }
        long id = nextFileId;
        Path temporary = directory.resolve(SSTableFormat.fileName(id) + ".tmp");
        Path destination = sstPath(directory, id);
        SSTableReader reader = null;
        try {
            writeSstable(temporary, destination, mem.snapshot());
            reader = SSTableReader.open(destination);
            List<Long> ids = new ArrayList<>(tableIds);
            ids.add(id);
            // Every sequence below nextSequence is in this table or an older one.
            Manifest.store(directory, Manifest.of(nextSequence, id + 1, ids));
        } catch (IOException | RuntimeException failure) {
            if (reader != null) {
                suppressClose(failure, reader);
            }
            deleteIfExists(failure, temporary);
            deleteIfExists(failure, destination);
            if (failure instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new LsmException("flush failed", failure);
        }
        tables.add(reader);
        tableIds.add(id);
        nextFileId = id + 1;
        flushedSequence = nextSequence;
        mem.clear();
        try {
            wal.reset();
        } catch (IOException failure) {
            throw new LsmException("wal reset failed after flush", failure);
        }
    }

    private void compactLocked() {
        if (tables.isEmpty()) {
            return;
        }
        List<VersionMerge.ScanCursor> cursors = new ArrayList<>(tables.size());
        for (SSTableReader table : tables) {
            cursors.add(table.cursor(null, null));
        }
        List<SstEntry> merged = VersionMerge.merge(cursors);

        long newId = -1;
        Path temporary = null;
        Path destination = null;
        SSTableReader fresh = null;
        if (!merged.isEmpty()) {
            newId = nextFileId;
            temporary = directory.resolve(SSTableFormat.fileName(newId) + ".tmp");
            destination = sstPath(directory, newId);
            try {
                writeSstable(temporary, destination, merged);
                fresh = SSTableReader.open(destination);
            } catch (IOException | RuntimeException failure) {
                if (fresh != null) {
                    suppressClose(failure, fresh);
                }
                deleteIfExists(failure, temporary);
                deleteIfExists(failure, destination);
                if (failure instanceof RuntimeException runtime) {
                    throw runtime;
                }
                throw new LsmException("compaction failed", failure);
            }
        }

        List<Long> newIds = newId < 0 ? List.of() : List.of(newId);
        long publishedFileId = newId < 0 ? nextFileId : newId + 1;
        try {
            Manifest.store(directory, Manifest.of(flushedSequence, publishedFileId, newIds));
        } catch (IOException failure) {
            if (fresh != null) {
                suppressClose(failure, fresh);
            }
            deleteIfExists(failure, temporary);
            deleteIfExists(failure, destination);
            throw new LsmException("compaction failed", failure);
        }

        List<SSTableReader> retired = new ArrayList<>(tables);
        List<Long> retiredIds = new ArrayList<>(tableIds);
        tables.clear();
        tableIds.clear();
        if (fresh != null) {
            tables.add(fresh);
            tableIds.add(newId);
            nextFileId = publishedFileId;
        }
        LsmException failure = null;
        for (SSTableReader old : retired) {
            failure = closeOne(failure, old);
        }
        for (long id : retiredIds) {
            try {
                Files.deleteIfExists(sstPath(directory, id));
            } catch (IOException deleteFailure) {
                failure = accumulate(failure, deleteFailure);
            }
        }
        if (failure != null) {
            throw failure;
        }
    }

    private void writeSstable(Path temporary, Path destination, List<SstEntry> entries) throws IOException {
        try (FileChannel channel = FileChannel.open(
                temporary,
                StandardOpenOption.CREATE,
                StandardOpenOption.WRITE,
                StandardOpenOption.TRUNCATE_EXISTING)) {
            SSTableWriter.write(channel, entries, options.blockSizeBytes(), options.bloomBitsPerKey());
            channel.force(true);
        }
        try {
            Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException unsupported) {
            Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private void ensureOpen() {
        if (closed) {
            throw new IllegalStateException("closed");
        }
    }

    private static Path sstPath(Path directory, long id) {
        return directory.resolve(SSTableFormat.fileName(id));
    }

    private static void deleteStrayFiles(Path directory, Manifest manifest) throws IOException {
        Set<String> live = new HashSet<>();
        for (long id : manifest.sstableIds) {
            live.add(SSTableFormat.fileName(id));
        }
        try (Stream<Path> listing = Files.list(directory)) {
            for (Path path : listing.toList()) {
                if (!Files.isRegularFile(path)) {
                    continue;
                }
                String name = path.getFileName().toString();
                boolean temporary = name.endsWith(".tmp");
                boolean orphan = name.startsWith("sst-") && name.endsWith(".sst") && !live.contains(name);
                if (temporary || orphan) {
                    Files.deleteIfExists(path);
                }
            }
        }
    }

    private static void deleteIfExists(Throwable failure, Path path) {
        if (path == null) {
            return;
        }
        try {
            Files.deleteIfExists(path);
        } catch (IOException deleteFailure) {
            failure.addSuppressed(deleteFailure);
        }
    }

    private static void suppressClose(Throwable failure, Closeable closeable) {
        try {
            closeable.close();
        } catch (IOException closeFailure) {
            failure.addSuppressed(closeFailure);
        }
    }

    private static LsmException closeOne(LsmException failure, Closeable closeable) {
        try {
            closeable.close();
        } catch (IOException closeFailure) {
            return accumulate(failure, closeFailure);
        }
        return failure;
    }

    private static LsmException accumulate(LsmException failure, IOException cause) {
        if (failure == null) {
            return new LsmException("close failed", cause);
        }
        failure.addSuppressed(cause);
        return failure;
    }
}
