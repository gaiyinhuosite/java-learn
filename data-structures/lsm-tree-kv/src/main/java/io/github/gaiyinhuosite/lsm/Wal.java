package io.github.gaiyinhuosite.lsm;

import java.io.Closeable;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;

/**
 * Append-only log of puts and deletes.
 *
 * <p>A record is {@code int32 length + payload + int32 crc32(payload)}. Recovery replays every
 * record whose checksum matches, then truncates a torn or corrupt tail. It does not try to
 * resync past the first bad record.
 */
final class Wal implements Closeable {

    static final int OP_PUT = 1;
    static final int OP_DELETE = 2;

    private static final int MIN_PAYLOAD = 13;
    private static final int MAX_PAYLOAD = 16 * 1024 * 1024;

    private final FileChannel channel;
    private long validEnd;

    Wal(Path path) throws IOException {
        this.channel = FileChannel.open(
                path,
                StandardOpenOption.CREATE,
                StandardOpenOption.READ,
                StandardOpenOption.WRITE);
    }

    void appendPut(long sequence, byte[] key, byte[] value) throws IOException {
        append(sequence, OP_PUT, key, value);
    }

    void appendDelete(long sequence, byte[] key) throws IOException {
        append(sequence, OP_DELETE, key, null);
    }

    List<Record> recover() throws IOException {
        long size = channel.size();
        if (size > Integer.MAX_VALUE) {
            throw new LsmException("wal is too large");
        }
        byte[] data = size == 0 ? new byte[0] : Io.readFully(channel, 0, (int) size);
        int offset = 0;
        List<Record> records = new ArrayList<>();
        while (offset < data.length) {
            int next = readRecord(data, offset, records);
            if (next < 0) {
                break;
            }
            offset = next;
        }
        if (offset != data.length) {
            channel.truncate(offset);
            channel.force(true);
        }
        validEnd = offset;
        return records;
    }

    void reset() throws IOException {
        channel.truncate(0);
        channel.force(true);
        validEnd = 0;
    }

    @Override
    public void close() throws IOException {
        channel.close();
    }

    private void append(long sequence, int op, byte[] key, byte[] value) throws IOException {
        byte[] payload = encode(sequence, op, key, value);
        ByteBuffer frame = ByteBuffer.allocate(4 + payload.length + 4).order(ByteOrder.BIG_ENDIAN);
        frame.putInt(payload.length);
        frame.put(payload);
        frame.putInt(Checksums.crc32(payload, 0, payload.length));
        long start = validEnd;
        try {
            Io.writeFully(channel, start, frame.array());
            channel.force(true);
        } catch (IOException failure) {
            channel.truncate(start);
            throw failure;
        }
        validEnd = start + frame.array().length;
    }

    /** @return the offset after this record, or -1 when the tail is torn or corrupt */
    private static int readRecord(byte[] data, int offset, List<Record> records) {
        if (data.length - offset < 4) {
            return -1;
        }
        int length = ByteBuffer.wrap(data, offset, 4).order(ByteOrder.BIG_ENDIAN).getInt();
        if (length < MIN_PAYLOAD || length > MAX_PAYLOAD || data.length - offset < 4 + length + 4) {
            return -1;
        }
        int stored = ByteBuffer.wrap(data, offset + 4 + length, 4).order(ByteOrder.BIG_ENDIAN).getInt();
        if (stored != Checksums.crc32(data, offset + 4, length)) {
            return -1;
        }
        Record record = decode(data, offset + 4, length);
        if (record == null) {
            return -1;
        }
        records.add(record);
        return offset + 4 + length + 4;
    }

    private static byte[] encode(long sequence, int op, byte[] key, byte[] value) {
        int size = 8 + 1 + 4 + key.length;
        if (op == OP_PUT) {
            size += 4 + value.length;
        }
        ByteBuffer buffer = ByteBuffer.allocate(size).order(ByteOrder.BIG_ENDIAN);
        buffer.putLong(sequence);
        buffer.put((byte) op);
        buffer.putInt(key.length);
        buffer.put(key);
        if (op == OP_PUT) {
            buffer.putInt(value.length);
            buffer.put(value);
        }
        return buffer.array();
    }

    private static Record decode(byte[] data, int offset, int length) {
        ByteBuffer buffer = ByteBuffer.wrap(data, offset, length).order(ByteOrder.BIG_ENDIAN);
        if (buffer.remaining() < MIN_PAYLOAD) {
            return null;
        }
        long sequence = buffer.getLong();
        if (sequence <= 0) {
            return null;
        }
        int op = buffer.get() & 0xff;
        int keyLength = buffer.getInt();
        if (keyLength < 0 || keyLength > buffer.remaining()) {
            return null;
        }
        byte[] key = new byte[keyLength];
        buffer.get(key);
        if (op == OP_DELETE) {
            return buffer.hasRemaining() ? null : new Record(sequence, key, null);
        }
        if (op != OP_PUT || buffer.remaining() < 4) {
            return null;
        }
        int valueLength = buffer.getInt();
        if (valueLength < 0 || valueLength != buffer.remaining()) {
            return null;
        }
        byte[] value = new byte[valueLength];
        buffer.get(value);
        return new Record(sequence, key, value);
    }

    /** A null {@code value} is a tombstone. */
    record Record(long sequence, byte[] key, byte[] value) {
    }
}
