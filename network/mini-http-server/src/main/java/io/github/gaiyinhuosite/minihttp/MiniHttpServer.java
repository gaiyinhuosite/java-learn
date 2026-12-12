package io.github.gaiyinhuosite.minihttp;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.StandardSocketOptions;
import java.nio.ByteBuffer;
import java.nio.channels.CancelledKeyException;
import java.nio.channels.ClosedSelectorException;
import java.nio.channels.SelectionKey;
import java.nio.channels.Selector;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Non-blocking HTTP/1.1 server. One selector thread accepts connections and moves bytes. A fixed
 * worker pool runs middleware and the router so a slow handler does not stall the event loop.
 *
 * <p>The selector keeps reading while a request is in flight, so the next request on a keep-alive
 * connection can sit in the per-connection buffer (pipelining). Responses are written in order.
 * Call {@link #close()} from outside a request handler; it stops accept, finishes work already
 * queued, then closes the sockets.
 */
public final class MiniHttpServer implements AutoCloseable {

    private static final Logger LOG = Logger.getLogger(MiniHttpServer.class.getName());
    private static final int READ_BUFFER = 16 * 1024;

    private final ServerConfig config;
    private final RequestParser parser;
    private final Handler handler;
    private final AtomicBoolean running = new AtomicBoolean(true);
    private final AtomicBoolean closeStarted = new AtomicBoolean();
    private final CountDownLatch closeFinished = new CountDownLatch(1);
    private final ConcurrentLinkedQueue<Runnable> tasks = new ConcurrentLinkedQueue<>();

    private Selector selector;
    private ServerSocketChannel serverChannel;
    private ExecutorService pool;
    private Thread selectorThread;
    private volatile int boundPort;

    private MiniHttpServer(ServerConfig config, Router router, List<Middleware> middleware) {
        this.config = Objects.requireNonNull(config, "config");
        this.parser = new RequestParser(
                config.maxRequestLineBytes(), config.maxHeaderBytes(), config.maxBodyBytes());
        this.handler = Middlewares.compose(
                List.copyOf(Objects.requireNonNull(middleware, "middleware")),
                Objects.requireNonNull(router, "router")::dispatch);
    }

    public static MiniHttpServer start(ServerConfig config, Router router) throws IOException {
        return start(config, router, List.of(Middlewares.exceptions(), Middlewares.timing()));
    }

    public static MiniHttpServer start(ServerConfig config, Router router, List<Middleware> middleware)
            throws IOException {
        MiniHttpServer server = new MiniHttpServer(config, router, middleware);
        try {
            server.bindAndLoop();
        } catch (IOException | RuntimeException ex) {
            server.close();
            throw ex;
        }
        return server;
    }

    /** The port actually bound. This is not zero when the configured port was {@code 0}. */
    public int port() {
        return boundPort;
    }

    @Override
    public void close() {
        if (!closeStarted.compareAndSet(false, true)) {
            try {
                closeFinished.await();
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
            return;
        }
        running.set(false);
        Selector current = selector;
        if (current != null && current.isOpen()) {
            current.wakeup();
        }
        Thread thread = selectorThread;
        if (thread != null && Thread.currentThread() != thread) {
            try {
                thread.join(config.shutdownGrace().toMillis());
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        }
        ExecutorService workers = pool;
        if (workers != null) {
            workers.shutdown();
            try {
                if (!workers.awaitTermination(config.shutdownGrace().toMillis(), TimeUnit.MILLISECONDS)) {
                    workers.shutdownNow();
                    workers.awaitTermination(500L, TimeUnit.MILLISECONDS);
                }
            } catch (InterruptedException ex) {
                workers.shutdownNow();
                Thread.currentThread().interrupt();
            }
        }
        if (thread != null && thread.isAlive() && Thread.currentThread() != thread) {
            if (current != null) {
                try {
                    current.close();
                } catch (IOException ignored) {
                    // the selector thread is closing it too
                }
            }
            try {
                thread.join(1000L);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        }
        if (thread == null) {
            closeAllChannels();
        }
        closeFinished.countDown();
    }

    private void bindAndLoop() throws IOException {
        selector = Selector.open();
        pool = newPool();
        serverChannel = ServerSocketChannel.open();
        serverChannel.setOption(StandardSocketOptions.SO_REUSEADDR, true);
        serverChannel.configureBlocking(false);
        serverChannel.bind(new InetSocketAddress(config.host(), config.port()), config.backlog());
        InetSocketAddress bound = (InetSocketAddress) serverChannel.getLocalAddress();
        boundPort = bound.getPort();
        if (boundPort <= 0) {
            throw new IOException("bind failed");
        }
        serverChannel.register(selector, SelectionKey.OP_ACCEPT);
        selectorThread = new Thread(this::loop, "mini-http-selector");
        selectorThread.setDaemon(true);
        selectorThread.start();
    }

    private ExecutorService newPool() {
        AtomicInteger ids = new AtomicInteger();
        ThreadFactory factory = runnable -> {
            Thread thread = new Thread(runnable, "mini-http-worker-" + ids.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        };
        return new ThreadPoolExecutor(
                config.workerThreads(),
                config.workerThreads(),
                0L,
                TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(config.queueCapacity()),
                factory,
                new ThreadPoolExecutor.AbortPolicy());
    }

    private void loop() {
        ByteBuffer scratch = ByteBuffer.allocate(READ_BUFFER);
        try {
            while (selector.isOpen()) {
                runTasks();
                if (!running.get()) {
                    stopAccepting();
                    if (!busy()) {
                        break;
                    }
                }
                selector.select(200L);
                runTasks();
                if (!selector.isOpen()) {
                    break;
                }
                processSelected(scratch);
            }
        } catch (ClosedSelectorException ex) {
            // close() forced the selector shut
        } catch (IOException ex) {
            if (running.get()) {
                LOG.log(Level.WARNING, "selector loop failed: {0}", ex.toString());
            }
        } finally {
            closeAllChannels();
        }
    }

    private void runTasks() {
        Runnable task;
        while ((task = tasks.poll()) != null) {
            task.run();
        }
    }

    private boolean busy() {
        for (SelectionKey key : selector.keys()) {
            if (key.attachment() instanceof Connection conn
                    && (conn.processing || !conn.outbound.isEmpty())) {
                return true;
            }
        }
        return false;
    }

    private void stopAccepting() {
        if (serverChannel == null || !serverChannel.isOpen()) {
            return;
        }
        try {
            serverChannel.close();
        } catch (IOException ignored) {
            // shutting down
        }
    }

    private void processSelected(ByteBuffer scratch) {
        Iterator<SelectionKey> keys = selector.selectedKeys().iterator();
        while (keys.hasNext()) {
            SelectionKey key = keys.next();
            keys.remove();
            try {
                if (!key.isValid()) {
                    continue;
                }
                if (key.isAcceptable()) {
                    accept();
                    continue;
                }
                if (!(key.attachment() instanceof Connection conn) || conn.closed) {
                    continue;
                }
                if (key.isValid() && key.isWritable()) {
                    write(conn);
                }
                if (key.isValid() && key.isReadable()) {
                    read(conn, scratch);
                }
            } catch (CancelledKeyException ex) {
                closeKey(key);
            } catch (IOException ex) {
                closeKey(key);
            }
        }
    }

    private void accept() throws IOException {
        SocketChannel channel = serverChannel.accept();
        if (channel == null) {
            return;
        }
        try {
            channel.configureBlocking(false);
            channel.setOption(StandardSocketOptions.TCP_NODELAY, true);
            Connection conn = new Connection(channel);
            conn.key = channel.register(selector, SelectionKey.OP_READ, conn);
        } catch (IOException ex) {
            try {
                channel.close();
            } catch (IOException ignored) {
                // already closed
            }
        }
    }

    private void read(Connection conn, ByteBuffer scratch) throws IOException {
        if (conn.closed || conn.closeAfterWrite) {
            return;
        }
        scratch.clear();
        int n = conn.channel.read(scratch);
        if (n < 0) {
            conn.readClosed = true;
            if (!conn.processing && conn.outbound.isEmpty()) {
                closeConnection(conn);
            } else {
                arm(conn);
            }
            return;
        }
        if (n == 0) {
            return;
        }
        scratch.flip();
        conn.inbound.append(scratch);
        int limit = config.maxHeaderBytes() + config.maxBodyBytes() + scratch.capacity();
        if (conn.inbound.size() > limit) {
            fail(conn, 400, "bad request");
            return;
        }
        tryDispatch(conn);
    }

    private void write(Connection conn) throws IOException {
        if (conn.closed) {
            return;
        }
        while (!conn.outbound.isEmpty()) {
            ByteBuffer buf = conn.outbound.peek();
            conn.channel.write(buf);
            if (buf.hasRemaining()) {
                return;
            }
            conn.outbound.poll();
        }
        if (conn.closeAfterWrite || conn.readClosed) {
            discardAndClose(conn);
            return;
        }
        arm(conn);
        tryDispatch(conn);
    }

    private void tryDispatch(Connection conn) {
        if (conn.closed || conn.processing || conn.closeAfterWrite) {
            return;
        }
        RequestParser.Result result = parser.parse(conn.inbound.array(), conn.inbound.size());
        if (result.needsMore()) {
            arm(conn);
            return;
        }
        if (result.error()) {
            fail(conn, result.status(), result.message());
            return;
        }
        conn.inbound.discard(result.consumed());
        conn.processing = true;
        HttpRequest request = result.request();
        arm(conn);
        try {
            pool.execute(() -> workerRun(conn, request));
        } catch (RejectedExecutionException ex) {
            conn.processing = false;
            fail(conn, 503, "unavailable");
        }
    }

    private void workerRun(Connection conn, HttpRequest request) {
        String version = request.version();
        byte[] payload;
        boolean keep;
        try {
            HttpResponse response = new HttpResponse();
            response.keepAlive(request.keepAlive() && running.get());
            Exchange exchange = new Exchange(request, response);
            try {
                handler.handle(exchange);
            } catch (Exception ex) {
                LOG.log(Level.WARNING, "request failed: {0}", ex.toString());
                response.keepAlive(false);
                response.status(500).text("internal server error");
            }
            if (!running.get()) {
                response.keepAlive(false);
            }
            keep = response.keepAlive();
            payload = response.toWire(version);
        } catch (RuntimeException ex) {
            LOG.log(Level.WARNING, "response failed: {0}", ex.toString());
            HttpResponse fallback = new HttpResponse();
            fallback.keepAlive(false).status(500).text("internal server error");
            payload = fallback.toWire(version);
            keep = false;
        }
        byte[] bytes = payload;
        boolean keepAlive = keep;
        offerSelector(() -> {
            if (conn.closed) {
                return;
            }
            conn.outbound.add(ByteBuffer.wrap(bytes));
            conn.processing = false;
            if (!keepAlive || conn.readClosed) {
                conn.closeAfterWrite = true;
            }
            arm(conn);
            tryDispatch(conn);
        });
    }

    private void fail(Connection conn, int status, String message) {
        HttpResponse response = new HttpResponse();
        response.keepAlive(false).status(status).text(message == null ? "bad request" : message);
        conn.outbound.add(ByteBuffer.wrap(response.toWire("HTTP/1.1")));
        conn.closeAfterWrite = true;
        conn.inbound.clear();
        arm(conn);
    }

    private void offerSelector(Runnable task) {
        tasks.add(task);
        Selector current = selector;
        if (current != null && current.isOpen()) {
            current.wakeup();
        }
    }

    private void arm(Connection conn) {
        SelectionKey key = conn.key;
        if (key == null || !key.isValid() || conn.closed) {
            return;
        }
        int ops = 0;
        int limit = config.maxHeaderBytes() + config.maxBodyBytes();
        if (!conn.readClosed && !conn.closeAfterWrite && conn.inbound.size() <= limit) {
            ops |= SelectionKey.OP_READ;
        }
        if (!conn.outbound.isEmpty()) {
            ops |= SelectionKey.OP_WRITE;
        }
        try {
            if (ops == 0) {
                if (conn.processing) {
                    key.interestOps(0);
                } else {
                    closeConnection(conn);
                }
                return;
            }
            key.interestOps(ops);
        } catch (CancelledKeyException ex) {
            closeConnection(conn);
        }
    }

    private void discardAndClose(Connection conn) {
        ByteBuffer junk = ByteBuffer.allocate(1024);
        try {
            int dropped = 0;
            while (dropped < 8192) {
                junk.clear();
                int n = conn.channel.read(junk);
                if (n <= 0) {
                    break;
                }
                dropped += n;
            }
        } catch (IOException ignored) {
            // the peer already went away
        }
        closeConnection(conn);
    }

    private void closeConnection(Connection conn) {
        if (conn.closed) {
            return;
        }
        conn.closed = true;
        try {
            conn.channel.close();
        } catch (IOException ignored) {
            // already closed
        }
    }

    private void closeKey(SelectionKey key) {
        if (key.attachment() instanceof Connection conn) {
            closeConnection(conn);
            return;
        }
        try {
            key.channel().close();
        } catch (IOException ignored) {
            // already closed
        }
    }

    private void closeAllChannels() {
        if (serverChannel != null) {
            try {
                serverChannel.close();
            } catch (IOException ignored) {
                // shutting down
            }
        }
        Selector current = selector;
        if (current == null) {
            return;
        }
        try {
            for (SelectionKey key : current.keys()) {
                if (key.attachment() instanceof Connection conn) {
                    conn.closed = true;
                }
                try {
                    key.channel().close();
                } catch (IOException ignored) {
                    // shutting down
                }
            }
        } catch (ClosedSelectorException ex) {
            // already closed
        }
        try {
            if (current.isOpen()) {
                current.close();
            }
        } catch (IOException ignored) {
            // shutting down
        }
    }

    private static final class Connection {

        private final SocketChannel channel;
        private final Inbound inbound = new Inbound();
        private final ArrayDeque<ByteBuffer> outbound = new ArrayDeque<>();
        private SelectionKey key;
        private boolean processing;
        private boolean closeAfterWrite;
        private boolean readClosed;
        private volatile boolean closed;

        private Connection(SocketChannel channel) {
            this.channel = channel;
        }
    }

    private static final class Inbound {

        private byte[] data = new byte[256];
        private int size;

        private int size() {
            return size;
        }

        private byte[] array() {
            return data;
        }

        private void append(ByteBuffer buffer) {
            int len = buffer.remaining();
            ensure(size + len);
            buffer.get(data, size, len);
            size += len;
        }

        private void discard(int count) {
            if (count < 0 || count > size) {
                throw new IllegalArgumentException("count");
            }
            int rest = size - count;
            if (count > 0 && rest > 0) {
                System.arraycopy(data, count, data, 0, rest);
            }
            size = rest;
        }

        private void clear() {
            size = 0;
        }

        private void ensure(int needed) {
            if (needed < 0) {
                throw new IllegalArgumentException("needed");
            }
            if (needed <= data.length) {
                return;
            }
            int cap = data.length;
            while (cap < needed) {
                if (cap > Integer.MAX_VALUE / 2) {
                    cap = needed;
                    break;
                }
                cap *= 2;
            }
            data = Arrays.copyOf(data, cap);
        }
    }
}
