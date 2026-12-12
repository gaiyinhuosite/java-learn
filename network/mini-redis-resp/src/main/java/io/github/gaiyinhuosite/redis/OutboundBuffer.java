package io.github.gaiyinhuosite.redis;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.WritableByteChannel;
import java.util.ArrayDeque;

/**
 * Bytes waiting to be written on one connection. {@link #writeTo} stops when the channel accepts
 * nothing, and the unsent tail stays queued, so a full TCP window does not block the event loop.
 */
final class OutboundBuffer {

    private final ArrayDeque<ByteBuffer> queue = new ArrayDeque<>();
    private int size;

    void add(byte[] data) {
        if (data.length == 0) {
            return;
        }
        queue.addLast(ByteBuffer.wrap(data));
        size += data.length;
    }

    int size() {
        return size;
    }

    boolean isEmpty() {
        return queue.isEmpty();
    }

    void writeTo(WritableByteChannel channel) throws IOException {
        while (!queue.isEmpty()) {
            ByteBuffer head = queue.peekFirst();
            int written = channel.write(head);
            if (written == 0) {
                return;
            }
            if (written < 0) {
                throw new IOException("channel write");
            }
            size -= written;
            if (!head.hasRemaining()) {
                queue.pollFirst();
            }
        }
    }
}
