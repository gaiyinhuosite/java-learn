package io.github.gaiyinhuosite.redis;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.ClosedChannelException;
import java.nio.channels.WritableByteChannel;
import org.junit.jupiter.api.Test;

class OutboundBufferTest {

    @Test
    void partialWritesLeaveTheTailQueued() throws IOException {
        OutboundBuffer outbound = new OutboundBuffer();
        outbound.add(new byte[] {1, 2, 3, 4, 5});
        outbound.add(new byte[] {6, 7});
        LimitedChannel channel = new LimitedChannel();

        channel.allow(2);
        outbound.writeTo(channel);
        assertEquals(5, outbound.size());
        assertFalse(outbound.isEmpty());

        channel.allow(1);
        outbound.writeTo(channel);
        assertEquals(4, outbound.size());

        channel.allow(0);
        outbound.writeTo(channel);
        assertEquals(4, outbound.size());

        channel.allow(100);
        outbound.writeTo(channel);
        assertTrue(outbound.isEmpty());
        assertArrayEquals(new byte[] {1, 2, 3, 4, 5, 6, 7}, channel.bytes());
    }

    @Test
    void emptyPayloadIsIgnored() {
        OutboundBuffer outbound = new OutboundBuffer();
        outbound.add(new byte[0]);
        assertTrue(outbound.isEmpty());
    }

    private static final class LimitedChannel implements WritableByteChannel {
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();
        private int allow;
        private boolean open = true;

        void allow(int bytes) {
            this.allow = bytes;
        }

        byte[] bytes() {
            return out.toByteArray();
        }

        @Override
        public int write(ByteBuffer src) throws IOException {
            if (!open) {
                throw new ClosedChannelException();
            }
            if (allow <= 0 || !src.hasRemaining()) {
                return 0;
            }
            int n = Math.min(allow, src.remaining());
            byte[] tmp = new byte[n];
            src.get(tmp);
            out.write(tmp);
            allow -= n;
            return n;
        }

        @Override
        public boolean isOpen() {
            return open;
        }

        @Override
        public void close() {
            open = false;
        }
    }
}
