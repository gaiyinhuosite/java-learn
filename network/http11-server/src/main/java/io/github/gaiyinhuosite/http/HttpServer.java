package io.github.gaiyinhuosite.http;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * HTTP/1.1 server on a blocking {@link ServerSocket}.
 *
 * <p>One thread accepts. Each connection is a task on a pool whose core and max sizes are the
 * same, in front of an {@link ArrayBlockingQueue}. When every worker is busy and the queue is
 * full, the accept thread writes {@code 503} and closes that socket. The queue is never unbounded,
 * and the accept thread does not run the request itself.
 *
 * <p>A connection occupies its worker until the peer closes, the idle timer fires, or
 * {@link #close()} runs. {@code close} stops accept, drops sockets that are waiting for the next
 * request, and waits {@code shutdownGrace} for workers that are already inside a request. Whatever
 * is left is interrupted and the socket is closed. A handler blocked in {@code sleep} or
 * {@code wait} comes back. A handler that swallows the interrupt and never touches the socket
 * keeps running; that is the usual Java limit on stopping a thread.
 *
 * <p>Worker and accept threads are daemons. {@code close} is what releases the port.
 */
public final class HttpServer implements AutoCloseable {

    private static final int BACKLOG = 50;

    private final HttpServerConfig config;
    private final Router router;
    private final RequestParser parser;
    private final ServerSocket serverSocket;
    private final Set<LiveConnection> lives = ConcurrentHashMap.newKeySet();
    private final AtomicBoolean shuttingDown = new AtomicBoolean();
    private final Object closeLock = new Object();

    private ThreadPoolExecutor pool;
    private Thread acceptThread;
    private volatile boolean awaitingGrace;

    private HttpServer(HttpServerConfig config, Router router, ServerSocket serverSocket) {
        this.config = config;
        this.router = router;
        this.parser = new RequestParser(config);
        this.serverSocket = serverSocket;
    }

    public static HttpServer start(HttpServerConfig config) throws IOException {
        return start(config, Router.defaults());
    }

    public static HttpServer start(HttpServerConfig config, Router router) throws IOException {
        HttpServerConfig checked = Objects.requireNonNull(config, "config");
        Router checkedRouter = Objects.requireNonNull(router, "router");
        ServerSocket serverSocket = new ServerSocket();
        try {
            serverSocket.setReuseAddress(true);
            serverSocket.bind(new InetSocketAddress(checked.host(), checked.port()), BACKLOG);
        } catch (IOException e) {
            try {
                serverSocket.close();
            } catch (IOException closed) {
                e.addSuppressed(closed);
            }
            throw e;
        }
        HttpServer server = new HttpServer(checked, checkedRouter, serverSocket);
        server.startThreads();
        return server;
    }

    public int port() {
        return serverSocket.getLocalPort();
    }

    /**
     * Stop accepting, finish in-flight requests within the grace period, then interrupt the rest.
     * A second call waits until the first one has finished.
     */
    @Override
    public void close() {
        synchronized (closeLock) {
            if (!shuttingDown.compareAndSet(false, true)) {
                return;
            }
            closeServerSocket();
            joinAccept();
            for (LiveConnection live : lives) {
                live.closeIfIdle();
            }
            if (pool == null) {
                return;
            }
            pool.shutdown();
            if (!awaitPool(config.shutdownGraceMillis())) {
                List<Runnable> dropped = pool.shutdownNow();
                for (Runnable task : dropped) {
                    if (task instanceof ConnectionWorker worker) {
                        worker.abandon();
                    }
                }
                for (LiveConnection live : lives) {
                    live.forceClose();
                }
                awaitPool(1_000);
            }
        }
    }

    int queued() {
        return pool.getQueue().size();
    }

    boolean isAwaitingGrace() {
        return awaitingGrace;
    }

    HttpServerConfig config() {
        return config;
    }

    Router router() {
        return router;
    }

    RequestParser parser() {
        return parser;
    }

    AtomicBoolean shuttingDownFlag() {
        return shuttingDown;
    }

    void track(LiveConnection live) {
        lives.add(live);
    }

    void untrack(LiveConnection live) {
        lives.remove(live);
    }

    private void startThreads() {
        pool = new ThreadPoolExecutor(
                config.workerThreads(),
                config.workerThreads(),
                0L,
                TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(config.queueCapacity()),
                new WorkerThreads(),
                this::rejectTask);
        acceptThread = new Thread(this::acceptLoop, "http-accept");
        acceptThread.setDaemon(true);
        acceptThread.start();
    }

    private void acceptLoop() {
        while (!shuttingDown.get()) {
            Socket socket;
            try {
                socket = serverSocket.accept();
            } catch (IOException e) {
                return;
            }
            try {
                socket.setTcpNoDelay(true);
            } catch (IOException e) {
                LiveConnection.closeQuietly(socket);
                continue;
            }
            pool.execute(new ConnectionWorker(socket, this));
        }
    }

    private void rejectTask(Runnable task, ThreadPoolExecutor executor) {
        if (!(task instanceof ConnectionWorker worker)) {
            return;
        }
        if (shuttingDown.get() || executor.isShutdown()) {
            worker.abandon();
        } else {
            worker.reject();
        }
    }

    private void closeServerSocket() {
        try {
            serverSocket.close();
        } catch (IOException ignored) {
            // accept unblocks either way
        }
    }

    private void joinAccept() {
        if (acceptThread == null) {
            return;
        }
        try {
            acceptThread.join(1_000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private boolean awaitPool(long millis) {
        awaitingGrace = true;
        try {
            return pool.awaitTermination(millis, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } finally {
            awaitingGrace = false;
        }
    }

    private static final class WorkerThreads implements ThreadFactory {
        private final AtomicInteger ids = new AtomicInteger();

        @Override
        public Thread newThread(Runnable runnable) {
            Thread thread = new Thread(runnable, "http-worker-" + ids.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        }
    }
}
