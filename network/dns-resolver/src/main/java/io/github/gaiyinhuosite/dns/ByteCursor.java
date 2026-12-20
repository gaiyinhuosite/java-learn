package io.github.gaiyinhuosite.dns;

final class ByteCursor {

    private final byte[] data;
    private int pos;

    ByteCursor(byte[] data) {
        this.data = data;
    }

    int position() {
        return pos;
    }

    void position(int pos) {
        if (pos < 0 || pos > data.length) {
            throw new DnsException("offset out of range: " + pos);
        }
        this.pos = pos;
    }

    int remaining() {
        return data.length - pos;
    }

    int u8() {
        need(1);
        return data[pos++] & 0xFF;
    }

    int u16() {
        need(2);
        int value = ((data[pos] & 0xFF) << 8) | (data[pos + 1] & 0xFF);
        pos += 2;
        return value;
    }

    long u32() {
        need(4);
        long value = ((long) (data[pos] & 0xFF) << 24)
                | ((data[pos + 1] & 0xFF) << 16)
                | ((data[pos + 2] & 0xFF) << 8)
                | (data[pos + 3] & 0xFF);
        pos += 4;
        return value;
    }

    byte[] bytes(int length) {
        need(length);
        byte[] out = new byte[length];
        System.arraycopy(data, pos, out, 0, length);
        pos += length;
        return out;
    }

    byte[] raw() {
        return data;
    }

    private void need(int n) {
        if (n < 0 || remaining() < n) {
            throw new DnsException("truncated DNS message at offset " + pos);
        }
    }
}
