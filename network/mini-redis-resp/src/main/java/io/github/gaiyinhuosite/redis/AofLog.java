package io.github.gaiyinhuosite.redis;

import java.io.Closeable;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;

/**
 * Append-only file of mutating commands, each one a RESP2 array of bulk strings.
 *
 * <p>On open, complete commands are replayed and a truncated tail is cut back to the last good
 * offset. A complete value that is not a bulk-string array is corruption: startup fails and the
 * file is left as it was. {@link RedisServerConfig.AofSync#ALWAYS} calls {@code force} after each
 * append, so a crash loses at most the record that was mid-write.
 */
final class AofLog implements Closeable {

    @FunctionalInterface
    interface ReplayHandler {
        void replay(List<byte[]> args) throws IOException;
    }

    private final FileChannel channel;
    private final RedisServerConfig.AofSync sync;
    private final RespLimits limits;

    private AofLog(FileChannel channel, RedisServerConfig.AofSync sync, RespLimits limits) {
        this.channel = channel;
        this.sync = sync;
        this.limits = limits;
    }

    static AofLog open(Path path, RedisServerConfig.AofSync sync, RespLimits limits) throws IOException {
        FileChannel channel = FileChannel.open(
                path, StandardOpenOption.CREATE, StandardOpenOption.READ, StandardOpenOption.WRITE);
        return new AofLog(channel, sync, limits);
    }

    /**
     * Replay every complete command and truncate a partial trailing record.
     *
     * @return number of commands applied
     */
    int replay(ReplayHandler handler) throws IOException {
        RespDecoder decoder = new RespDecoder(limits);
        ByteBuffer chunk = ByteBuffer.allocate(8192);
        int applied = 0;
        while (true) {
            int n = channel.read(chunk);
            if (n <= 0) {
                break;
            }
            chunk.flip();
            decoder.feed(chunk);
            chunk.clear();
            applied += drain(decoder, handler);
        }
        applied += drain(decoder, handler);
        long good = decoder.consumed();
        if (decoder.buffered() > 0) {
            channel.truncate(good);
            channel.force(true);
        }
        channel.position(good);
        return applied;
    }

    void append(byte[] payload) throws IOException {
        ByteBuffer buffer = ByteBuffer.wrap(payload);
        while (buffer.hasRemaining()) {
            int n = channel.write(buffer);
            if (n <= 0) {
                throw new IOException("aof write stalled");
            }
        }
        if (sync == RedisServerConfig.AofSync.ALWAYS) {
            channel.force(true);
        }
    }

    @Override
    public void close() throws IOException {
        channel.close();
    }

    private static int drain(RespDecoder decoder, ReplayHandler handler) throws IOException {
        int applied = 0;
        while (true) {
            long offset = decoder.consumed();
            RespValue value;
            try {
                value = decoder.poll();
            } catch (RespProtocolException e) {
                throw new IOException("corrupt aof at offset " + offset, e);
            }
            if (value == null) {
                return applied;
            }
            handler.replay(argsOf(value));
            applied++;
        }
    }

    private static List<byte[]> argsOf(RespValue value) throws IOException {
        if (value.kind() != RespValue.Kind.ARRAY || value.elements() == null) {
            throw new IOException("corrupt aof: expected array");
        }
        List<RespValue> elements = value.elements();
        List<byte[]> args = new ArrayList<>(elements.size());
        for (RespValue element : elements) {
            if (element.kind() != RespValue.Kind.BULK || element.bulk() == null) {
                throw new IOException("corrupt aof: expected bulk");
            }
            args.add(element.bulk());
        }
        return args;
    }
}
