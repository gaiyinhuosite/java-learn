package io.github.gaiyinhuosite.redis;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.ReadableByteChannel;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Incremental RESP2 decoder. {@link #poll()} returns null until a whole value is buffered, so a
 * command split across TCP reads, or several commands in one read, both work.
 *
 * <p>A value is rejected as soon as the bytes already present cannot be legal: a bad type, a lone
 * CR, a length past the configured cap, or a bulk body whose following CRLF is wrong. Needing more
 * bytes is not an error.
 */
public final class RespDecoder {

    static final int MAX_DEPTH = 32;

    private final RespLimits limits;
    private byte[] buf;
    private int readPos;
    private int writePos;
    private long consumed;

    public RespDecoder() {
        this(RespLimits.defaults());
    }

    public RespDecoder(int maxBulkBytes) {
        this(new RespLimits(64 * 1024, maxBulkBytes, 1 << 20, maxBulkBytes + (64 * 1024)));
    }

    RespDecoder(RespLimits limits) {
        this.limits = limits;
        this.buf = new byte[Math.min(8192, limits.maxFrameBytes)];
    }

    /** Append bytes. The array is copied. */
    public void feed(byte[] src, int off, int len) {
        if (off < 0 || len < 0 || off > src.length - len) {
            throw new IndexOutOfBoundsException();
        }
        ensure(len);
        System.arraycopy(src, off, buf, writePos, len);
        writePos += len;
    }

    public void feed(ByteBuffer src) {
        int len = src.remaining();
        ensure(len);
        src.get(buf, writePos, len);
        writePos += len;
    }

    /**
     * Read from a non-blocking channel into this decoder's buffer.
     *
     * @return bytes read, or {@code -1} at end of stream
     */
    public int readFrom(ReadableByteChannel channel) throws IOException {
        if (readPos > 0 && buf.length - writePos < 4096) {
            compact();
        }
        int free = buf.length - writePos;
        if (free == 0) {
            ensure(1);
            free = buf.length - writePos;
        }
        int chunk = Math.min(free, 64 * 1024);
        ByteBuffer view = ByteBuffer.wrap(buf, writePos, chunk);
        int n = channel.read(view);
        if (n > 0) {
            writePos += n;
        }
        return n;
    }

    /** Next complete value, or null if the buffer stops in the middle of one. */
    public RespValue poll() {
        Parse parsed = tryParse(readPos, 1);
        if (parsed == null) {
            return null;
        }
        advance(parsed.end);
        return parsed.value;
    }

    public int buffered() {
        return writePos - readPos;
    }

    /** Bytes discarded from the front of the stream after successful {@link #poll()} calls. */
    public long consumed() {
        return consumed;
    }

    private Parse tryParse(int pos, int depth) {
        if (pos >= writePos) {
            return null;
        }
        byte type = buf[pos];
        return switch (type) {
            case '+', '-', ':' -> parseLine(type, pos);
            case '$' -> parseBulk(pos);
            case '*' -> parseArray(pos, depth);
            default -> throw new RespProtocolException("bad type");
        };
    }

    private Parse parseLine(byte type, int pos) {
        int lineEnd = findCrlf(pos + 1);
        if (lineEnd < 0) {
            return null;
        }
        if (type == '+') {
            return new Parse(RespValue.simple(latin1(pos + 1, lineEnd)), lineEnd + 2);
        }
        if (type == '-') {
            return new Parse(RespValue.error(latin1(pos + 1, lineEnd)), lineEnd + 2);
        }
        long value = parseLong(pos + 1, lineEnd);
        return new Parse(RespValue.integer(value), lineEnd + 2);
    }

    private Parse parseBulk(int pos) {
        int lineEnd = findCrlf(pos + 1);
        if (lineEnd < 0) {
            return null;
        }
        long len = parseLong(pos + 1, lineEnd);
        int headerEnd = lineEnd + 2;
        if (len == -1) {
            return new Parse(RespValue.nullBulk(), headerEnd);
        }
        if (len < 0 || len > limits.maxBulkBytes) {
            throw new RespProtocolException("invalid bulk length");
        }
        if ((long) writePos - headerEnd < len + 2) {
            return null;
        }
        int bodyEnd = headerEnd + (int) len;
        if (buf[bodyEnd] != '\r' || buf[bodyEnd + 1] != '\n') {
            throw new RespProtocolException("bulk missing CRLF");
        }
        byte[] data = Arrays.copyOfRange(buf, headerEnd, bodyEnd);
        return new Parse(RespValue.bulk(data), bodyEnd + 2);
    }

    private Parse parseArray(int pos, int depth) {
        if (depth > MAX_DEPTH) {
            throw new RespProtocolException("nesting too deep");
        }
        int lineEnd = findCrlf(pos + 1);
        if (lineEnd < 0) {
            return null;
        }
        long len = parseLong(pos + 1, lineEnd);
        int cursor = lineEnd + 2;
        if (len == -1) {
            return new Parse(RespValue.nullArray(), cursor);
        }
        if (len < 0 || len > limits.maxArrayElements) {
            throw new RespProtocolException("invalid array length");
        }
        int count = (int) len;
        if (count == 0) {
            return new Parse(RespValue.array(List.of()), cursor);
        }
        List<RespValue> elements = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            Parse child = tryParse(cursor, depth + 1);
            if (child == null) {
                return null;
            }
            elements.add(child.value);
            cursor = child.end;
        }
        return new Parse(RespValue.array(elements), cursor);
    }

    /**
     * Index of CR in a CRLF starting at {@code from}, or -1 if the line is still incomplete.
     * A CR that is not the last buffered byte and is not followed by LF is an error. Content longer
     * than {@code maxLineBytes} is an error even when the CRLF has not arrived.
     */
    private int findCrlf(int from) {
        int maxContentEnd = from + limits.maxLineBytes;
        int i = from;
        while (i < writePos) {
            if (buf[i] == '\r') {
                if (i > maxContentEnd) {
                    throw new RespProtocolException("line too long");
                }
                if (i + 1 >= writePos) {
                    return -1;
                }
                if (buf[i + 1] != '\n') {
                    throw new RespProtocolException("lone CR");
                }
                return i;
            }
            if (i >= maxContentEnd) {
                throw new RespProtocolException("line too long");
            }
            i++;
        }
        return -1;
    }

    private long parseLong(int from, int to) {
        try {
            return RedisNumbers.parse(buf, from, to);
        } catch (NumberFormatException e) {
            throw new RespProtocolException("bad integer");
        }
    }

    private String latin1(int from, int to) {
        return new String(buf, from, to - from, java.nio.charset.StandardCharsets.ISO_8859_1);
    }

    private void advance(int newRead) {
        consumed += (newRead - readPos);
        readPos = newRead;
        if (readPos >= 8192 && readPos * 2 >= writePos) {
            compact();
        }
    }

    private void compact() {
        int len = writePos - readPos;
        if (len > 0) {
            System.arraycopy(buf, readPos, buf, 0, len);
        }
        writePos = len;
        readPos = 0;
    }

    private void ensure(int additional) {
        long need = (long) writePos + additional;
        if (need <= buf.length) {
            return;
        }
        if (readPos > 0) {
            compact();
            need = (long) writePos + additional;
        }
        if (need <= buf.length) {
            return;
        }
        if (need > limits.maxFrameBytes) {
            throw new RespProtocolException("frame too large");
        }
        int cap = buf.length;
        while (cap < need) {
            int grown = cap * 2;
            if (grown < cap || grown > limits.maxFrameBytes) {
                cap = limits.maxFrameBytes;
                break;
            }
            cap = grown;
        }
        if (cap < need) {
            throw new RespProtocolException("frame too large");
        }
        buf = Arrays.copyOf(buf, cap);
    }

    private record Parse(RespValue value, int end) {}
}
