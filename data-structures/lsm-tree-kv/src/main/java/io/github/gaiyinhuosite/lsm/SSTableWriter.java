package io.github.gaiyinhuosite.lsm;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.util.ArrayList;
import java.util.List;

/** Writes one sorted run: data blocks, Bloom filter, sparse index, footer. */
final class SSTableWriter {

    private SSTableWriter() {
    }

    static void write(FileChannel channel, List<SstEntry> entries, int blockSize, int bitsPerKey)
            throws IOException {
        if (entries.isEmpty()) {
            throw new IllegalArgumentException("empty sstable");
        }
        byte[] previous = null;
        for (SstEntry entry : entries) {
            if (entry.key() == null) {
                throw new IllegalArgumentException("key");
            }
            if (entry.sequence() <= 0) {
                throw new IllegalArgumentException("sequence");
            }
            if (previous != null && Bytes.compare(previous, entry.key()) >= 0) {
                throw new IllegalArgumentException("keys must be strictly increasing");
            }
            previous = entry.key();
        }

        BloomFilter bloom = BloomFilter.create(entries.size(), bitsPerKey);
        List<BlockRef> index = new ArrayList<>();
        List<SstEntry> block = new ArrayList<>();
        int blockBytes = Integer.BYTES;
        long offset = 0;
        for (SstEntry entry : entries) {
            int encoded = encodedSize(entry);
            if (!block.isEmpty() && blockBytes + encoded > blockSize) {
                offset = writeBlock(channel, offset, block, index, bloom);
                block = new ArrayList<>();
                blockBytes = Integer.BYTES;
            }
            block.add(entry);
            blockBytes += encoded;
        }
        offset = writeBlock(channel, offset, block, index, bloom);

        byte[] bloomBytes = bloom.toBytes();
        long bloomOffset = offset;
        Io.writeFully(channel, bloomOffset, bloomBytes);
        offset += bloomBytes.length;

        byte[] indexBytes = encodeIndex(index);
        long indexOffset = offset;
        Io.writeFully(channel, indexOffset, indexBytes);
        offset += indexBytes.length;

        byte[] footer = encodeFooter(bloomOffset, bloomBytes.length, indexOffset, indexBytes.length);
        Io.writeFully(channel, offset, footer);
        long end = offset + footer.length;
        if (channel.size() < end) {
            throw new IOException("sstable shorter than the footer");
        }
        channel.truncate(end);
    }

    private static long writeBlock(
            FileChannel channel,
            long offset,
            List<SstEntry> block,
            List<BlockRef> index,
            BloomFilter bloom) throws IOException {
        byte[] encoded = encodeBlock(block);
        Io.writeFully(channel, offset, encoded);
        index.add(new BlockRef(Bytes.copy(block.get(0).key()), offset, encoded.length));
        for (SstEntry entry : block) {
            bloom.add(entry.key());
        }
        return offset + encoded.length;
    }

    private static int encodedSize(SstEntry entry) {
        int size = Integer.BYTES + entry.key().length + Long.BYTES + 1;
        if (entry.value() != null) {
            size += Integer.BYTES + entry.value().length;
        }
        return size;
    }

    private static byte[] encodeBlock(List<SstEntry> entries) {
        int body = Integer.BYTES;
        for (SstEntry entry : entries) {
            body += encodedSize(entry);
        }
        ByteBuffer buffer = ByteBuffer.allocate(body + Integer.BYTES).order(ByteOrder.BIG_ENDIAN);
        buffer.putInt(entries.size());
        for (SstEntry entry : entries) {
            buffer.putInt(entry.key().length);
            buffer.put(entry.key());
            buffer.putLong(entry.sequence());
            if (entry.value() == null) {
                buffer.put(SSTableFormat.TOMBSTONE);
            } else {
                buffer.put(SSTableFormat.VALUE);
                buffer.putInt(entry.value().length);
                buffer.put(entry.value());
            }
        }
        if (buffer.position() != body) {
            throw new IllegalStateException("block encoding size");
        }
        buffer.putInt(Checksums.crc32(buffer.array(), 0, body));
        return buffer.array();
    }

    private static byte[] encodeIndex(List<BlockRef> index) {
        int body = Integer.BYTES;
        for (BlockRef block : index) {
            body += Integer.BYTES + block.firstKey.length + Long.BYTES + Integer.BYTES;
        }
        ByteBuffer buffer = ByteBuffer.allocate(body + Integer.BYTES).order(ByteOrder.BIG_ENDIAN);
        buffer.putInt(index.size());
        for (BlockRef block : index) {
            buffer.putInt(block.firstKey.length);
            buffer.put(block.firstKey);
            buffer.putLong(block.offset);
            buffer.putInt(block.length);
        }
        buffer.putInt(Checksums.crc32(buffer.array(), 0, body));
        return buffer.array();
    }

    private static byte[] encodeFooter(long bloomOffset, int bloomLength, long indexOffset, int indexLength) {
        ByteBuffer buffer = ByteBuffer.allocate(SSTableFormat.FOOTER_LENGTH).order(ByteOrder.BIG_ENDIAN);
        buffer.putLong(bloomOffset);
        buffer.putLong(bloomLength);
        buffer.putLong(indexOffset);
        buffer.putLong(indexLength);
        buffer.putInt(Checksums.crc32(buffer.array(), 0, 32));
        buffer.put(SSTableFormat.MAGIC);
        if (buffer.hasRemaining()) {
            throw new IllegalStateException("footer size");
        }
        return buffer.array();
    }

    private record BlockRef(byte[] firstKey, long offset, int length) {
    }
}
