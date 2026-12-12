package io.github.gaiyinhuosite.redis;

import java.io.Closeable;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.StandardSocketOptions;
import java.nio.channels.ClosedSelectorException;
import java.nio.channels.SelectionKey;
import java.nio.channels.Selector;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Redis-compatible server on one non-blocking event loop.
 *
 * <p>A single thread owns the {@link Selector}, the dictionary, and the AOF. Clients are
 * concurrent because each connection is a {@link SocketChannel} with its own read buffer
 * ({@link RespDecoder}) and write buffer ({@link OutboundBuffer}); the loop never blocks in a
 * socket read or write. A command split across reads waits in the decoder. Several commands in one
 * read are executed in order, and the replies are queued together.
 *
 * <p>The thread is a daemon. {@link #close()} is what releases the port. A second {@code close}
 * waits until the first one has finished.
 */
public final class RedisServer implements AutoCloseable {

    static final String PROTOCOL_ERROR = "ERR Protocol error";

    private static final int BACKLOG = 128;
    private static final int PAUSE_READS_AT = 1024 * 1024;

    private final RedisServerConfig config;
    private final RedisStore store;
    private final CommandExecutor commands;
    private final Selector selector;
    private final ServerSocketChannel serverChannel;
    private final int port;
    private final AtomicBoolean open = new AtomicBoolean(true);
    private final Object closeLock = new Object();

    private AofLog aof;
    private Thread loopThread;
    private int clients;

    private RedisServer(
            RedisServerConfig config,
            RedisStore store,
            CommandExecutor commands,
            AofLog aof,
            Selector selector,
            ServerSocketChannel serverChannel,
            int port) {
        this.config = config;
        this.store = store;
        this.commands = commands;
        this.aof = aof;
        this.selector = selector;
        this.serverChannel = serverChannel;
        this.port = port;
    }

    public static RedisServer start(RedisServerConfig config) throws IOException {
        RedisServerConfig checked = Objects.requireNonNull(config, "config");
        RedisStore store = new RedisStore(checked.clock(), checked.activeExpireSampleSize());
        AofLog aof = null;
        Selector selector = null;
        ServerSocketChannel serverChannel = null;
        try {
            if (checked.aofPath() != null) {
                aof = AofLog.open(checked.aofPath(), checked.aofSync(), checked.limits());
            }
            CommandExecutor commands = new CommandExecutor(store, aof);
            if (aof != null) {
                aof.replay(commands::replay);
            }
            selector = Selector.open();
            serverChannel = ServerSocketChannel.open();
            serverChannel.setOption(StandardSocketOptions.SO_REUSEADDR, true);
            serverChannel.configureBlocking(false);
            serverChannel.bind(new InetSocketAddress(checked.host(), checked.port()), BACKLOG);
            int port = ((InetSocketAddress) serverChannel.getLocalAddress()).getPort();
            serverChannel.register(selector, SelectionKey.OP_ACCEPT);
            RedisServer server = new RedisServer(checked, store, commands, aof, selector, serverChannel, port);
            server.commands.bindClients(server::connectedClients);
            server.startLoop();
            return server;
        } catch (IOException | RuntimeException e) {
            closeQuiet(serverChannel);
            closeQuiet(selector);
            closeQuiet(aof);
            throw e;
        }
    }

    public int port() {
        return port;
    }

    /**
     * Stop the loop, close sockets, and close the AOF. A second call waits for the first.
     */
    @Override
    public void close() {
        synchronized (closeLock) {
            if (!open.compareAndSet(true, false)) {
                return;
            }
            selector.wakeup();
            Thread thread = loopThread;
            if (thread != null && thread != Thread.currentThread()) {
                try {
                    thread.join(5_000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            closeAof();
        }
    }

    private int connectedClients() {
        return clients;
    }

    private void startLoop() {
        loopThread = new Thread(this::loop, "redis-nio");
        loopThread.setDaemon(true);
        loopThread.start();
    }

    private void loop() {
        try {
            while (open.get()) {
                selector.select(config.selectorTimeoutMillis());
                if (!open.get()) {
                    break;
                }
                if (config.activeExpire()) {
                    store.activeExpire();
                }
                Iterator<SelectionKey> keys = selector.selectedKeys().iterator();
                while (keys.hasNext()) {
                    SelectionKey key = keys.next();
                    keys.remove();
                    if (!key.isValid()) {
                        continue;
                    }
                    try {
                        if (key.isAcceptable()) {
                            onAccept(key);
                        }
                        if (key.isValid() && key.isReadable()) {
                            onRead(key, (Connection) key.attachment());
                        }
                        if (key.isValid() && key.isWritable()) {
                            onWrite(key, (Connection) key.attachment());
                        }
                    } catch (IOException | RuntimeException e) {
                        closeQuiet(key);
                    }
                }
            }
        } catch (IOException | ClosedSelectorException e) {
            // The selector is closing, or select failed. Sockets are dropped below.
        } finally {
            closeChannels();
        }
    }

    private void onAccept(SelectionKey key) throws IOException {
        ServerSocketChannel listening = (ServerSocketChannel) key.channel();
        SocketChannel channel = listening.accept();
        if (channel == null) {
            return;
        }
        try {
            channel.configureBlocking(false);
            channel.setOption(StandardSocketOptions.TCP_NODELAY, true);
            if (config.sendBufferBytes() > 0) {
                channel.setOption(StandardSocketOptions.SO_SNDBUF, config.sendBufferBytes());
            }
            Connection conn = new Connection(channel, new RespDecoder(config.limits()));
            channel.register(selector, SelectionKey.OP_READ, conn);
            clients++;
        } catch (IOException e) {
            closeQuiet(channel);
        }
    }

    private void onRead(SelectionKey key, Connection conn) throws IOException {
        if (conn.closeAfterWrite) {
            flush(key, conn);
            return;
        }
        boolean eof = false;
        while (!conn.closeAfterWrite && conn.outbound.size() < PAUSE_READS_AT) {
            int n;
            try {
                n = conn.decoder.readFrom(conn.channel);
            } catch (RespProtocolException e) {
                enqueue(conn, RespValue.error(PROTOCOL_ERROR));
                conn.closeAfterWrite = true;
                break;
            }
            if (n < 0) {
                eof = true;
                break;
            }
            if (n == 0) {
                break;
            }
            drain(conn);
        }
        if (eof) {
            drain(conn);
            conn.closeAfterWrite = true;
        }
        flush(key, conn);
    }

    private void onWrite(SelectionKey key, Connection conn) throws IOException {
        flush(key, conn);
    }

    private void drain(Connection conn) {
        while (!conn.closeAfterWrite) {
            RespValue value;
            try {
                value = conn.decoder.poll();
            } catch (RespProtocolException e) {
                enqueue(conn, RespValue.error(PROTOCOL_ERROR));
                conn.closeAfterWrite = true;
                return;
            }
            if (value == null) {
                return;
            }
            List<byte[]> args = commandArgs(value);
            if (args == null) {
                enqueue(conn, RespValue.error(PROTOCOL_ERROR));
                conn.closeAfterWrite = true;
                return;
            }
            try {
                RespValue reply = commands.execute(args);
                enqueue(conn, reply);
                if (commands.quitRequested()) {
                    conn.closeAfterWrite = true;
                    return;
                }
            } catch (UncheckedIOException e) {
                enqueue(conn, RespValue.error("ERR aof write failed"));
                conn.closeAfterWrite = true;
                return;
            }
        }
    }

    private static List<byte[]> commandArgs(RespValue value) {
        if (value.kind() != RespValue.Kind.ARRAY || value.elements() == null) {
            return null;
        }
        List<RespValue> elements = value.elements();
        List<byte[]> args = new ArrayList<>(elements.size());
        for (RespValue element : elements) {
            if (element.kind() != RespValue.Kind.BULK || element.bulk() == null) {
                return null;
            }
            args.add(element.bulk());
        }
        return args;
    }

    private void flush(SelectionKey key, Connection conn) throws IOException {
        if (!key.isValid()) {
            return;
        }
        if (!conn.outbound.isEmpty()) {
            conn.outbound.writeTo(conn.channel);
        }
        if (!key.isValid()) {
            return;
        }
        if (conn.outbound.isEmpty() && conn.closeAfterWrite) {
            closeQuiet(key);
            return;
        }
        touchInterest(key, conn);
    }

    private void touchInterest(SelectionKey key, Connection conn) {
        if (!key.isValid()) {
            return;
        }
        int ops = 0;
        if (!conn.closeAfterWrite && conn.outbound.size() < PAUSE_READS_AT) {
            ops |= SelectionKey.OP_READ;
        }
        if (!conn.outbound.isEmpty()) {
            ops |= SelectionKey.OP_WRITE;
        }
        if (ops == 0) {
            closeQuiet(key);
            return;
        }
        key.interestOps(ops);
    }

    private void closeQuiet(SelectionKey key) {
        Object attachment = key.attachment();
        try {
            key.channel().close();
        } catch (IOException ignored) {
            // already closed
        }
        key.cancel();
        if (attachment instanceof Connection conn && conn.markClosed()) {
            clients--;
        }
    }

    private void closeChannels() {
        closeQuiet(serverChannel);
        List<SelectionKey> keys = new ArrayList<>(selector.keys());
        for (SelectionKey key : keys) {
            closeQuiet(key);
        }
        try {
            selector.close();
        } catch (IOException ignored) {
            // shutting down
        }
    }

    private void closeAof() {
        AofLog log = aof;
        aof = null;
        closeQuiet(log);
    }

    private static void enqueue(Connection conn, RespValue value) {
        conn.outbound.add(value.encode());
    }

    private static void closeQuiet(Closeable closeable) {
        if (closeable == null) {
            return;
        }
        try {
            closeable.close();
        } catch (IOException ignored) {
            // startup or shutdown is already failing
        }
    }

    private static final class Connection {
        private final SocketChannel channel;
        private final RespDecoder decoder;
        private final OutboundBuffer outbound = new OutboundBuffer();
        private boolean closeAfterWrite;
        private boolean closed;

        private Connection(SocketChannel channel, RespDecoder decoder) {
            this.channel = channel;
            this.decoder = decoder;
        }

        private boolean markClosed() {
            if (closed) {
                return false;
            }
            closed = true;
            return true;
        }
    }
}
