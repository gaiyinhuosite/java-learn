package io.github.gaiyinhuosite.dns;

import java.io.ByteArrayOutputStream;

final class ByteSink {

    private final ByteArrayOutputStream out = new ByteArrayOutputStream();

    int size() {
        return out.size();
    }

    void u8(int value) {
        out.write(value & 0xFF);
    }

    void u16(int value) {
        out.write((value >> 8) & 0xFF);
        out.write(value & 0xFF);
    }

    void u32(long value) {
        out.write((int) ((value >> 24) & 0xFF));
        out.write((int) ((value >> 16) & 0xFF));
        out.write((int) ((value >> 8) & 0xFF));
        out.write((int) (value & 0xFF));
    }

    void bytes(byte[] data) {
        out.writeBytes(data);
    }

    byte[] toByteArray() {
        return out.toByteArray();
    }
}
