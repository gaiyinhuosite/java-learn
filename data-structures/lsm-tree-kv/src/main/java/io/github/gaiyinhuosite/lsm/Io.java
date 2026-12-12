package io.github.gaiyinhuosite.lsm;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;

final class Io {

    private Io() {
    }

    static void writeFully(FileChannel channel, long position, byte[] data) throws IOException {
        ByteBuffer buffer = ByteBuffer.wrap(data);
        long cursor = position;
        while (buffer.hasRemaining()) {
            int wrote = channel.write(buffer, cursor);
            if (wrote <= 0) {
                throw new IOException("short write at " + cursor);
            }
            cursor += wrote;
        }
    }

    static byte[] readFully(FileChannel channel, long position, int length) throws IOException {
        byte[] data = new byte[length];
        ByteBuffer buffer = ByteBuffer.wrap(data);
        long cursor = position;
        while (buffer.hasRemaining()) {
            int read = channel.read(buffer, cursor);
            if (read < 0) {
                throw new IOException("short read at " + cursor);
            }
            if (read == 0) {
                throw new IOException("read made no progress at " + cursor);
            }
            cursor += read;
        }
        return data;
    }
}
