package io.github.gaiyinhuosite.redis;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * One RESP2 value. Null bulk and null array are distinct from empty bulk and empty array.
 *
 * <p>Bulk bytes are owned by this value. Callers must not mutate them.
 */
public final class RespValue {

    /** RESP2 type tag. Null bulk and null array use {@link Kind#BULK} and {@link Kind#ARRAY}. */
    public enum Kind {
        SIMPLE,
        ERROR,
        INTEGER,
        BULK,
        ARRAY
    }

    private final Kind kind;
    private final String text;
    private final long integer;
    private final byte[] bulk;
    private final List<RespValue> elements;

    private RespValue(Kind kind, String text, long integer, byte[] bulk, List<RespValue> elements) {
        this.kind = kind;
        this.text = text;
        this.integer = integer;
        this.bulk = bulk;
        this.elements = elements;
    }

    public static RespValue simple(String text) {
        requireLine(text);
        return new RespValue(Kind.SIMPLE, text, 0L, null, null);
    }

    public static RespValue error(String text) {
        requireLine(text);
        return new RespValue(Kind.ERROR, text, 0L, null, null);
    }

    public static RespValue integer(long value) {
        return new RespValue(Kind.INTEGER, null, value, null, null);
    }

    public static RespValue bulk(byte[] data) {
        Objects.requireNonNull(data, "data");
        return new RespValue(Kind.BULK, null, 0L, data, null);
    }

    public static RespValue nullBulk() {
        return new RespValue(Kind.BULK, null, 0L, null, null);
    }

    public static RespValue array(List<RespValue> elements) {
        Objects.requireNonNull(elements, "elements");
        return new RespValue(Kind.ARRAY, null, 0L, null, List.copyOf(elements));
    }

    public static RespValue nullArray() {
        return new RespValue(Kind.ARRAY, null, 0L, null, null);
    }

    /** Encode a command as an array of bulk strings. */
    public static byte[] command(byte[]... args) {
        Objects.requireNonNull(args, "args");
        List<RespValue> parts = new ArrayList<>(args.length);
        for (byte[] arg : args) {
            parts.add(bulk(Objects.requireNonNull(arg, "arg")));
        }
        return array(parts).encode();
    }

    public Kind kind() {
        return kind;
    }

    public boolean isNull() {
        return (kind == Kind.BULK && bulk == null) || (kind == Kind.ARRAY && elements == null);
    }

    public String text() {
        if (kind != Kind.SIMPLE && kind != Kind.ERROR) {
            throw new IllegalStateException(kind.name());
        }
        return text;
    }

    public long integer() {
        if (kind != Kind.INTEGER) {
            throw new IllegalStateException(kind.name());
        }
        return integer;
    }

    /** Bulk payload, or null when this is a null bulk. */
    public byte[] bulk() {
        if (kind != Kind.BULK) {
            throw new IllegalStateException(kind.name());
        }
        return bulk;
    }

    /** Array elements, or null when this is a null array. */
    public List<RespValue> elements() {
        if (kind != Kind.ARRAY) {
            throw new IllegalStateException(kind.name());
        }
        return elements;
    }

    public byte[] encode() {
        Buf buf = new Buf();
        writeTo(buf);
        return buf.toByteArray();
    }

    private void writeTo(Buf buf) {
        switch (kind) {
            case SIMPLE -> writeLine(buf, '+', text);
            case ERROR -> writeLine(buf, '-', text);
            case INTEGER -> writeLine(buf, ':', Long.toString(integer));
            case BULK -> {
                if (bulk == null) {
                    buf.writeAscii("$-1\r\n");
                } else {
                    buf.writeAscii("$");
                    buf.writeAscii(Integer.toString(bulk.length));
                    buf.writeAscii("\r\n");
                    buf.write(bulk);
                    buf.writeAscii("\r\n");
                }
            }
            case ARRAY -> {
                if (elements == null) {
                    buf.writeAscii("*-1\r\n");
                } else {
                    buf.writeAscii("*");
                    buf.writeAscii(Integer.toString(elements.size()));
                    buf.writeAscii("\r\n");
                    for (RespValue element : elements) {
                        element.writeTo(buf);
                    }
                }
            }
            default -> throw new IllegalStateException(kind.name());
        }
    }

    private static void writeLine(Buf buf, char prefix, String text) {
        buf.write(prefix);
        buf.writeAscii(text);
        buf.writeAscii("\r\n");
    }

    private static void requireLine(String text) {
        Objects.requireNonNull(text, "text");
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\r' || c == '\n' || c > 0xFF) {
                throw new IllegalArgumentException("resp line");
            }
        }
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof RespValue other) || kind != other.kind) {
            return false;
        }
        return switch (kind) {
            case SIMPLE, ERROR -> text.equals(other.text);
            case INTEGER -> integer == other.integer;
            case BULK -> Arrays.equals(bulk, other.bulk);
            case ARRAY -> Objects.equals(elements, other.elements);
        };
    }

    @Override
    public int hashCode() {
        return switch (kind) {
            case SIMPLE, ERROR -> Objects.hash(kind, text);
            case INTEGER -> Objects.hash(kind, integer);
            case BULK -> Objects.hash(kind, Arrays.hashCode(bulk));
            case ARRAY -> Objects.hash(kind, elements);
        };
    }

    @Override
    public String toString() {
        return switch (kind) {
            case SIMPLE -> "+" + text;
            case ERROR -> "-" + text;
            case INTEGER -> ":" + integer;
            case BULK -> bulk == null ? "$-1" : "$" + RedisBytes.latin1(bulk);
            case ARRAY -> elements == null ? "*-1" : elements.toString();
        };
    }

    private static final class Buf {
        private byte[] data = new byte[64];
        private int size;

        void write(int value) {
            ensure(1);
            data[size++] = (byte) value;
        }

        void write(byte[] src) {
            ensure(src.length);
            System.arraycopy(src, 0, data, size, src.length);
            size += src.length;
        }

        void writeAscii(String text) {
            ensure(text.length());
            for (int i = 0; i < text.length(); i++) {
                data[size++] = (byte) text.charAt(i);
            }
        }

        byte[] toByteArray() {
            return Arrays.copyOf(data, size);
        }

        private void ensure(int extra) {
            long need = (long) size + extra;
            if (need <= data.length) {
                return;
            }
            if (need > Integer.MAX_VALUE - 8) {
                throw new IllegalArgumentException("resp too large");
            }
            int cap = data.length;
            while (cap < need) {
                if (cap > Integer.MAX_VALUE / 2) {
                    cap = (int) need;
                    break;
                }
                cap *= 2;
            }
            data = Arrays.copyOf(data, cap);
        }
    }
}
