package io.github.gaiyinhuosite.lsm;

import java.io.Closeable;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.NoSuchElementException;

/**
 * Immutable sorted table. The Bloom filter and the sparse index stay in memory; data blocks are
 * read when a lookup or a scan needs them.
 */
final class SSTableReader implements Closeable {

    private final Path path;
    private final FileChannel channel;
    private final BloomFilter bloom;
    private final BlockRef[] index;

    private SSTableReader(Path path, FileChannel channel, BloomFilter bloom, BlockRef[] index) {
        this.path = path;
        this.channel = channel;
        this.bloom = bloom;
        this.index = index;
    }

    static SSTableReader open(Path path) throws IOException {
        FileChannel channel = FileChannel.open(path, StandardOpenOption.READ);
        try {
            Parsed parsed = parse(path, channel, channel.size());
            return new SSTableReader(path, channel, parsed.bloom, parsed.index);
        } catch (IOException | RuntimeException failure) {
            try {
                channel.close();
            } catch (IOException closeFailure) {
                failure.addSuppressed(closeFailure);
            }
            throw failure;
        }
    }

    boolean mightContain(byte[] key) {
        return bloom.mightContain(key);
    }

    /** Null when this file has no row for the key. A null value inside the lookup is a tombstone. */
    Lookup lookup(byte[] key) {
        int block = findBlock(key);
        if (block < 0) {
            return null;
        }
        List<Stored> entries = readBlock(index[block]);
        int low = 0;
        int high = entries.size() - 1;
        while (low <= high) {
            int mid = (low + high) >>> 1;
            int compared = Bytes.compare(entries.get(mid).key, key);
            if (compared == 0) {
                Stored found = entries.get(mid);
                return new Lookup(found.sequence, found.value);
            }
            if (compared < 0) {
                low = mid + 1;
            } else {
                high = mid - 1;
            }
        }
        return null;
    }

    int blockCount() {
        return index.length;
    }

    VersionMerge.ScanCursor cursor(byte[] fromInclusive, byte[] toExclusive) {
        return new Cursor(fromInclusive, toExclusive);
    }

    @Override
    public void close() throws IOException {
        channel.close();
    }

    private int findBlock(byte[] key) {
        int low = 0;
        int high = index.length - 1;
        int found = -1;
        while (low <= high) {
            int mid = (low + high) >>> 1;
            if (Bytes.compare(index[mid].firstKey, key) <= 0) {
                found = mid;
                low = mid + 1;
            } else {
                high = mid - 1;
            }
        }
        return found;
    }

    private List<Stored> readBlock(BlockRef block) {
        final byte[] raw;
        try {
            raw = Io.readFully(channel, block.offset, block.length);
        } catch (IOException failure) {
            throw new LsmException("failed to read " + path, failure);
        }
        if (raw.length < 8) {
            throw new LsmException("truncated block in " + path);
        }
        int storedCrc = intAt(raw, raw.length - 4);
        if (storedCrc != Checksums.crc32(raw, 0, raw.length - 4)) {
            throw new LsmException("sstable block checksum mismatch in " + path);
        }
        ByteBuffer body = ByteBuffer.wrap(raw, 0, raw.length - 4).order(ByteOrder.BIG_ENDIAN);
        if (body.remaining() < Integer.BYTES) {
            throw new LsmException("truncated block in " + path);
        }
        int count = body.getInt();
        if (count <= 0 || count > body.remaining() / 13) {
            throw new LsmException("bad block entry count in " + path);
        }
        List<Stored> entries = new ArrayList<>(count);
        byte[] previous = null;
        for (int i = 0; i < count; i++) {
            Stored entry = readEntry(body);
            if (previous != null && Bytes.compare(previous, entry.key) >= 0) {
                throw new LsmException("unsorted block in " + path);
            }
            previous = entry.key;
            entries.add(entry);
        }
        if (body.hasRemaining()) {
            throw new LsmException("trailing bytes in a block of " + path);
        }
        if (Bytes.compare(entries.get(0).key, block.firstKey) != 0) {
            throw new LsmException("index key does not match the block in " + path);
        }
        return entries;
    }

    private Stored readEntry(ByteBuffer body) {
        if (body.remaining() < Integer.BYTES) {
            throw new LsmException("truncated entry in " + path);
        }
        int keyLength = body.getInt();
        if (keyLength < 0 || keyLength > body.remaining()) {
            throw new LsmException("bad key length in " + path);
        }
        byte[] key = new byte[keyLength];
        body.get(key);
        if (body.remaining() < Long.BYTES + 1) {
            throw new LsmException("truncated entry in " + path);
        }
        long sequence = body.getLong();
        if (sequence <= 0) {
            throw new LsmException("bad sequence in " + path);
        }
        byte flag = body.get();
        if (flag == SSTableFormat.TOMBSTONE) {
            return new Stored(key, sequence, null);
        }
        if (flag != SSTableFormat.VALUE || body.remaining() < Integer.BYTES) {
            throw new LsmException("bad entry flag in " + path);
        }
        int valueLength = body.getInt();
        if (valueLength < 0 || valueLength > body.remaining()) {
            throw new LsmException("bad value length in " + path);
        }
        byte[] value = new byte[valueLength];
        body.get(value);
        return new Stored(key, sequence, value);
    }

    private static Parsed parse(Path path, FileChannel channel, long size) throws IOException {
        if (size < SSTableFormat.FOOTER_LENGTH) {
            throw new LsmException("truncated sstable " + path);
        }
        byte[] footer = Io.readFully(channel, size - SSTableFormat.FOOTER_LENGTH, SSTableFormat.FOOTER_LENGTH);
        ByteBuffer footerBuffer = ByteBuffer.wrap(footer).order(ByteOrder.BIG_ENDIAN);
        long bloomOffset = footerBuffer.getLong();
        long bloomLength = footerBuffer.getLong();
        long indexOffset = footerBuffer.getLong();
        long indexLength = footerBuffer.getLong();
        int footerCrc = footerBuffer.getInt();
        byte[] magic = new byte[SSTableFormat.MAGIC.length];
        footerBuffer.get(magic);
        if (!Arrays.equals(magic, SSTableFormat.MAGIC)) {
            throw new LsmException("bad sstable magic " + path);
        }
        if (footerCrc != Checksums.crc32(footer, 0, 32)) {
            throw new LsmException("sstable footer checksum mismatch " + path);
        }
        if (bloomOffset <= 0 || bloomLength <= 0 || bloomLength > Integer.MAX_VALUE) {
            throw new LsmException("bad bloom section in " + path);
        }
        if (bloomOffset >= size || bloomLength > size - bloomOffset) {
            throw new LsmException("bloom section out of range in " + path);
        }
        if (indexOffset != bloomOffset + bloomLength) {
            throw new LsmException("sstable sections are not contiguous in " + path);
        }
        if (indexLength <= 0 || indexLength > Integer.MAX_VALUE || indexLength > size - indexOffset) {
            throw new LsmException("bad index section in " + path);
        }
        if (indexOffset + indexLength != size - SSTableFormat.FOOTER_LENGTH) {
            throw new LsmException("sstable footer is not at the end of " + path);
        }
        BloomFilter bloom = BloomFilter.fromBytes(Io.readFully(channel, bloomOffset, (int) bloomLength));
        BlockRef[] index = parseIndex(path, Io.readFully(channel, indexOffset, (int) indexLength), bloomOffset);
        return new Parsed(bloom, index);
    }

    private static BlockRef[] parseIndex(Path path, byte[] raw, long dataEnd) {
        if (raw.length < 8) {
            throw new LsmException("truncated index in " + path);
        }
        int storedCrc = intAt(raw, raw.length - 4);
        if (storedCrc != Checksums.crc32(raw, 0, raw.length - 4)) {
            throw new LsmException("sstable index checksum mismatch in " + path);
        }
        ByteBuffer body = ByteBuffer.wrap(raw, 0, raw.length - 4).order(ByteOrder.BIG_ENDIAN);
        int count = body.getInt();
        // key length + key + offset + block length, with an empty key, is 16 bytes.
        if (count <= 0 || count > body.remaining() / 16) {
            throw new LsmException("bad index entry count in " + path);
        }
        BlockRef[] blocks = new BlockRef[count];
        byte[] previousKey = null;
        long previousEnd = 0;
        for (int i = 0; i < count; i++) {
            if (body.remaining() < Integer.BYTES) {
                throw new LsmException("truncated index in " + path);
            }
            int keyLength = body.getInt();
            if (keyLength < 0 || keyLength > body.remaining()) {
                throw new LsmException("bad index key in " + path);
            }
            byte[] key = new byte[keyLength];
            body.get(key);
            if (body.remaining() < Long.BYTES + Integer.BYTES) {
                throw new LsmException("truncated index in " + path);
            }
            long blockOffset = body.getLong();
            int blockLength = body.getInt();
            if (blockOffset < previousEnd || blockLength <= 0) {
                throw new LsmException("bad block span in " + path);
            }
            if (blockOffset > dataEnd || (long) blockLength > dataEnd - blockOffset) {
                throw new LsmException("block span out of range in " + path);
            }
            if (previousKey != null && Bytes.compare(previousKey, key) >= 0) {
                throw new LsmException("unsorted index in " + path);
            }
            previousKey = key;
            previousEnd = blockOffset + blockLength;
            blocks[i] = new BlockRef(key, blockOffset, blockLength);
        }
        if (body.hasRemaining()) {
            throw new LsmException("trailing bytes in the index of " + path);
        }
        return blocks;
    }

    private static int intAt(byte[] data, int offset) {
        return ByteBuffer.wrap(data, offset, Integer.BYTES).order(ByteOrder.BIG_ENDIAN).getInt();
    }

    record Lookup(long sequence, byte[] value) {
    }

    private record Parsed(BloomFilter bloom, BlockRef[] index) {
    }

    private record BlockRef(byte[] firstKey, long offset, int length) {
    }

    private record Stored(byte[] key, long sequence, byte[] value) {
    }

    private final class Cursor implements VersionMerge.ScanCursor {
        private final byte[] toExclusive;
        private int blockIndex;
        private List<Stored> entries = List.of();
        private int indexInBlock;
        private Stored current;
        private boolean positioned;

        Cursor(byte[] fromInclusive, byte[] toExclusive) {
            this.toExclusive = toExclusive == null ? null : Bytes.copy(toExclusive);
            if (index.length == 0) {
                return;
            }
            if (fromInclusive == null || Bytes.compare(fromInclusive, index[0].firstKey) < 0) {
                blockIndex = 0;
            } else {
                blockIndex = findBlock(fromInclusive);
            }
            load();
            if (fromInclusive != null) {
                while (positioned && Bytes.compare(current.key, fromInclusive) < 0) {
                    advance();
                }
            }
            hideEnd();
        }

        @Override
        public boolean valid() {
            return positioned;
        }

        @Override
        public byte[] key() {
            return current.key;
        }

        @Override
        public long sequence() {
            return current.sequence;
        }

        @Override
        public byte[] value() {
            return current.value;
        }

        @Override
        public void next() {
            if (!positioned) {
                throw new NoSuchElementException();
            }
            advance();
            hideEnd();
        }

        private void advance() {
            indexInBlock++;
            if (indexInBlock < entries.size()) {
                current = entries.get(indexInBlock);
                positioned = true;
                return;
            }
            blockIndex++;
            load();
        }

        private void load() {
            if (blockIndex < 0 || blockIndex >= index.length) {
                positioned = false;
                current = null;
                return;
            }
            entries = readBlock(index[blockIndex]);
            indexInBlock = 0;
            current = entries.get(0);
            positioned = true;
        }

        private void hideEnd() {
            if (positioned && toExclusive != null && Bytes.compare(current.key, toExclusive) >= 0) {
                positioned = false;
            }
        }
    }
}
