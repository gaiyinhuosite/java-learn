package io.github.gaiyinhuosite.ledger;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Bounded pool of physical JDBC connections.
 *
 * <p>Checkout fails with {@link PoolTimeoutException} when every connection is still checked out
 * at the deadline. {@code close} on a borrowed connection returns it to the pool. Before the
 * connection is idle again the pool rolls it back if a transaction is still open, turns
 * auto-commit on, clears read-only, and sets isolation back to read committed.
 *
 * <p>The checkout lock is fair, so a thread already queued is served before one that arrives
 * later. Connections are opened on demand up to {@code maxSize} and kept until {@link #close()}.
 * HikariCP adds the parts this pool leaves out: idle and max-lifetime eviction, keepalive, a
 * validation query on borrow, leak detection, a statement cache, and JMX. A caller that never
 * closes a connection holds that slot until other callers time out. Enough for this ledger.
 */
public final class MiniConnectionPool implements AutoCloseable {

    private final String url;
    private final String user;
    private final String password;
    private final int maxSize;
    private final long acquireTimeoutNanos;
    private final ReentrantLock lock = new ReentrantLock(true);
    private final Condition idleAvailable = lock.newCondition();
    private final ArrayDeque<Connection> idle = new ArrayDeque<>();

    private int live;
    private boolean closed;

    public MiniConnectionPool(String url, String user, String password, int maxSize, Duration acquireTimeout) {
        this.url = Objects.requireNonNull(url, "url");
        this.user = Objects.requireNonNull(user, "user");
        this.password = Objects.requireNonNull(password, "password");
        if (url.isBlank()) {
            throw new IllegalArgumentException("url");
        }
        if (maxSize < 1) {
            throw new IllegalArgumentException("maxSize");
        }
        Objects.requireNonNull(acquireTimeout, "acquireTimeout");
        if (acquireTimeout.isZero() || acquireTimeout.isNegative()) {
            throw new IllegalArgumentException("acquireTimeout");
        }
        this.maxSize = maxSize;
        this.acquireTimeoutNanos = acquireTimeout.toNanos();
    }

    public Connection acquire() throws SQLException {
        lock.lock();
        try {
            long remaining = acquireTimeoutNanos;
            while (true) {
                if (closed) {
                    throw new SQLException("pool is closed");
                }
                Connection ready = takeIdle();
                if (ready != null) {
                    return wrap(ready);
                }
                if (live < maxSize) {
                    live++;
                    break;
                }
                if (remaining <= 0L) {
                    long waitedMs = TimeUnit.NANOSECONDS.toMillis(acquireTimeoutNanos);
                    throw new PoolTimeoutException(
                            "timed out after " + waitedMs + " ms waiting for a connection (size " + maxSize + ")");
                }
                try {
                    remaining = idleAvailable.awaitNanos(remaining);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new SQLException("interrupted while waiting for a connection", interrupted);
                }
            }
        } finally {
            lock.unlock();
        }

        Connection raw = openPhysical();
        lock.lock();
        try {
            if (closed) {
                closeQuietly(raw);
                live--;
                throw new SQLException("pool is closed");
            }
        } finally {
            lock.unlock();
        }
        return wrap(raw);
    }

    @Override
    public void close() {
        lock.lock();
        try {
            if (closed) {
                return;
            }
            closed = true;
            Connection raw;
            while ((raw = idle.pollFirst()) != null) {
                closeQuietly(raw);
                live--;
            }
            idleAvailable.signalAll();
        } finally {
            lock.unlock();
        }
    }

    private Connection openPhysical() throws SQLException {
        try {
            Connection raw = DriverManager.getConnection(url, user, password);
            raw.setAutoCommit(true);
            raw.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
            return raw;
        } catch (SQLException failure) {
            lock.lock();
            try {
                live--;
                idleAvailable.signal();
            } finally {
                lock.unlock();
            }
            throw failure;
        }
    }

    private Connection takeIdle() {
        while (true) {
            Connection candidate = idle.pollFirst();
            if (candidate == null) {
                return null;
            }
            try {
                if (!candidate.isClosed()) {
                    return candidate;
                }
            } catch (SQLException ignored) {
                // Drop it and try the next idle connection.
            }
            closeQuietly(candidate);
            live--;
        }
    }

    private void recycle(Connection raw) {
        boolean reusable;
        try {
            reusable = !raw.isClosed();
            if (reusable) {
                reset(raw);
            }
        } catch (SQLException resetFailed) {
            reusable = false;
        }
        lock.lock();
        try {
            if (!reusable || closed) {
                closeQuietly(raw);
                live--;
                idleAvailable.signal();
                return;
            }
            idle.addLast(raw);
            idleAvailable.signal();
        } finally {
            lock.unlock();
        }
    }

    private static void reset(Connection conn) throws SQLException {
        if (!conn.getAutoCommit()) {
            conn.rollback();
            conn.setAutoCommit(true);
        }
        if (conn.isReadOnly()) {
            conn.setReadOnly(false);
        }
        if (conn.getTransactionIsolation() != Connection.TRANSACTION_READ_COMMITTED) {
            conn.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
        }
        conn.clearWarnings();
    }

    private Connection wrap(Connection raw) {
        InvocationHandler handler = new ReturningHandler(raw);
        return (Connection) Proxy.newProxyInstance(
                Connection.class.getClassLoader(), new Class<?>[] {Connection.class}, handler);
    }

    private static void closeQuietly(Connection conn) {
        try {
            conn.close();
        } catch (SQLException ignored) {
            // The pool is already discarding this connection.
        }
    }

    private final class ReturningHandler implements InvocationHandler {

        private final Connection raw;
        private final AtomicBoolean returned = new AtomicBoolean();

        private ReturningHandler(Connection raw) {
            this.raw = raw;
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            if (method.getDeclaringClass() == Object.class) {
                return switch (method.getName()) {
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> args != null && args.length == 1 && proxy == args[0];
                    case "toString" -> "PooledConnection@" + System.identityHashCode(proxy);
                    default -> method.invoke(raw, args);
                };
            }
            String name = method.getName();
            if ("close".equals(name)) {
                if (returned.compareAndSet(false, true)) {
                    recycle(raw);
                }
                return null;
            }
            if ("isClosed".equals(name)) {
                return returned.get() || raw.isClosed();
            }
            if (returned.get()) {
                throw new SQLException("connection already returned to the pool");
            }
            if ("unwrap".equals(name)) {
                Class<?> type = (Class<?>) args[0];
                if (type.isInstance(proxy)) {
                    return proxy;
                }
                return raw.unwrap(type);
            }
            if ("isWrapperFor".equals(name)) {
                Class<?> type = (Class<?>) args[0];
                return type.isInstance(proxy) || raw.isWrapperFor(type);
            }
            try {
                return method.invoke(raw, args);
            } catch (InvocationTargetException wrapped) {
                Throwable cause = wrapped.getCause();
                throw cause == null ? wrapped : cause;
            }
        }
    }
}
