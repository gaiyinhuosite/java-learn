package io.github.gaiyinhuosite.orm;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import java.util.logging.Logger;

/**
 * Bounded pool of physical JDBC connections.
 *
 * <p>{@code minSize} connections are opened at {@link #open}. Checkout grows the pool up to
 * {@code maxSize} and fails with {@link PoolTimeoutException} when every connection is still
 * checked out at the deadline. {@code close} on a borrowed connection returns it. Before the
 * connection is idle again the pool rolls it back if a transaction is still open, turns
 * auto-commit on, clears read-only, and sets isolation back to read committed.
 *
 * <p>An idle connection is checked with {@link Connection#isValid(int)} before it is handed out.
 * A failed check drops that connection and, when the pool is below {@code minSize}, opens a
 * replacement. The checkout lock is fair.
 *
 * <p>When the leak threshold is positive, a daemon task and {@link #stats()} warn once per
 * checkout that stays out longer than the threshold. The warning includes the borrower's stack.
 * HikariCP also does idle eviction, max lifetime, a statement cache, and JMX. A caller that never
 * closes a connection holds that slot until other callers time out.
 */
public final class SimpleConnectionPool implements AutoCloseable {

    private static final Logger LOG = Logger.getLogger(SimpleConnectionPool.class.getName());

    private final PoolConfig config;
    private final ReentrantLock lock = new ReentrantLock(true);
    private final Condition idleAvailable = lock.newCondition();
    private final ArrayDeque<Connection> idle = new ArrayDeque<>();
    private final IdentityHashMap<Connection, Ticket> checkedOut = new IdentityHashMap<>();

    private int live;
    private int waiting;
    private int totalCreated;
    private long borrowTimeouts;
    private long leaksDetected;
    private long validationFailures;
    private boolean closed;
    private ScheduledExecutorService leakWatch;

    private SimpleConnectionPool(PoolConfig config) {
        this.config = config;
    }

    public static SimpleConnectionPool open(PoolConfig config) {
        Objects.requireNonNull(config, "config");
        SimpleConnectionPool pool = new SimpleConnectionPool(config);
        try {
            pool.prefill();
            pool.startLeakWatch();
            return pool;
        } catch (Throwable failure) {
            pool.close();
            if (failure instanceof SQLException sql) {
                throw new OrmException(text(sql), sql);
            }
            if (failure instanceof Error error) {
                throw error;
            }
            if (failure instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new OrmException(failure.getMessage(), failure);
        }
    }

    public Connection borrow() throws SQLException {
        int attemptLimit = config.maxSize() + 1;
        for (int attempt = 1; attempt <= attemptLimit; attempt++) {
            Connection raw = takeIdleOrCreate();
            if (healthy(raw)) {
                return wrap(raw);
            }
            discardBroken(raw);
        }
        throw new SQLException("connection validation failed repeatedly");
    }

    public PoolStats stats() {
        scanLeaks();
        lock.lock();
        try {
            return new PoolStats(
                    config.minSize(),
                    config.maxSize(),
                    idle.size(),
                    checkedOut.size(),
                    waiting,
                    live,
                    totalCreated,
                    borrowTimeouts,
                    leaksDetected,
                    validationFailures);
        } finally {
            lock.unlock();
        }
    }

    @Override
    public void close() {
        ScheduledExecutorService watch;
        lock.lock();
        try {
            if (closed) {
                return;
            }
            closed = true;
            watch = leakWatch;
            leakWatch = null;
            Connection raw;
            while ((raw = idle.pollFirst()) != null) {
                closeQuietly(raw);
                live--;
            }
            idleAvailable.signalAll();
        } finally {
            lock.unlock();
        }
        if (watch != null) {
            watch.shutdownNow();
        }
    }

    private void prefill() throws SQLException {
        for (int created = 0; created < config.minSize(); created++) {
            Connection raw = openPhysical();
            lock.lock();
            try {
                idle.addLast(raw);
                live++;
            } finally {
                lock.unlock();
            }
        }
    }

    private void startLeakWatch() {
        if (config.leakDetectionThreshold().isZero()) {
            return;
        }
        long periodMs = config.leakDetectionThreshold().toMillis();
        if (periodMs < 20L) {
            periodMs = 20L;
        } else if (periodMs > 1_000L) {
            periodMs = 1_000L;
        }
        leakWatch = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "mini-orm-leak-detector");
            thread.setDaemon(true);
            return thread;
        });
        leakWatch.scheduleWithFixedDelay(this::scanLeaksQuietly, periodMs, periodMs, TimeUnit.MILLISECONDS);
    }

    private void scanLeaksQuietly() {
        try {
            scanLeaks();
        } catch (RuntimeException ignored) {
            // A failed scan must not cancel the scheduled task.
        }
    }

    private void scanLeaks() {
        if (config.leakDetectionThreshold().isZero()) {
            return;
        }
        long now = System.nanoTime();
        long thresholdNanos = config.leakDetectionThreshold().toNanos();
        List<String> warnings = new ArrayList<>();
        lock.lock();
        try {
            for (Ticket ticket : checkedOut.values()) {
                long held = now - ticket.borrowedNanos;
                if (!ticket.warned && held >= thresholdNanos) {
                    ticket.warned = true;
                    leaksDetected++;
                    warnings.add("connection checked out for "
                            + TimeUnit.NANOSECONDS.toMillis(held)
                            + " ms without being returned"
                            + ticket.stack);
                }
            }
        } finally {
            lock.unlock();
        }
        for (String warning : warnings) {
            LOG.warning(warning);
        }
    }

    private Connection takeIdleOrCreate() throws SQLException {
        lock.lock();
        long remaining = config.borrowTimeout().toNanos();
        try {
            while (true) {
                if (closed) {
                    throw new SQLException("pool is closed");
                }
                Connection ready = idle.pollFirst();
                if (ready != null) {
                    return ready;
                }
                if (live < config.maxSize()) {
                    live++;
                    break;
                }
                if (remaining <= 0L) {
                    borrowTimeouts++;
                    long waitedMs = config.borrowTimeout().toMillis();
                    throw new PoolTimeoutException("timed out after "
                            + waitedMs
                            + " ms waiting for a connection (size "
                            + config.maxSize()
                            + ")");
                }
                waiting++;
                try {
                    remaining = idleAvailable.awaitNanos(remaining);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new SQLException("interrupted while waiting for a connection", interrupted);
                } finally {
                    waiting--;
                }
            }
        } finally {
            lock.unlock();
        }

        Connection raw;
        try {
            raw = openPhysical();
        } catch (SQLException failure) {
            abandonReservation();
            throw failure;
        } catch (RuntimeException failure) {
            abandonReservation();
            throw failure;
        }
        lock.lock();
        try {
            if (closed) {
                closeQuietly(raw);
                live--;
                throw new SQLException("pool is closed");
            }
            return raw;
        } finally {
            lock.unlock();
        }
    }

    private Connection openPhysical() throws SQLException {
        Connection raw = DriverManager.getConnection(config.url(), config.user(), config.password());
        try {
            raw.setAutoCommit(true);
            raw.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
        } catch (SQLException failure) {
            closeQuietly(raw);
            throw failure;
        }
        lock.lock();
        try {
            totalCreated++;
        } finally {
            lock.unlock();
        }
        return raw;
    }

    private boolean healthy(Connection raw) {
        try {
            if (raw.isClosed()) {
                return false;
            }
            return raw.isValid(validationSeconds());
        } catch (SQLException ignored) {
            return false;
        }
    }

    private int validationSeconds() {
        long seconds = config.validationTimeout().toSeconds();
        if (seconds < 1L) {
            return 1;
        }
        if (seconds > Integer.MAX_VALUE) {
            return Integer.MAX_VALUE;
        }
        return (int) seconds;
    }

    private void discardBroken(Connection raw) {
        closeQuietly(raw);
        lock.lock();
        try {
            validationFailures++;
            live--;
            idleAvailable.signal();
        } finally {
            lock.unlock();
        }
        replenishTowardMin();
    }

    private void replenishTowardMin() {
        while (true) {
            lock.lock();
            boolean reserved = false;
            try {
                if (closed || live >= config.minSize() || live >= config.maxSize()) {
                    return;
                }
                live++;
                reserved = true;
            } finally {
                lock.unlock();
            }
            if (!reserved) {
                return;
            }
            Connection raw;
            try {
                raw = openPhysical();
            } catch (SQLException failure) {
                abandonReservation();
                return;
            }
            lock.lock();
            try {
                if (closed) {
                    closeQuietly(raw);
                    live--;
                    return;
                }
                idle.addLast(raw);
                idleAvailable.signal();
            } finally {
                lock.unlock();
            }
        }
    }

    private void abandonReservation() {
        lock.lock();
        try {
            live--;
            idleAvailable.signal();
        } finally {
            lock.unlock();
        }
    }

    private Connection wrap(Connection raw) throws SQLException {
        ReturningHandler handler = new ReturningHandler(raw);
        Connection proxy = (Connection) Proxy.newProxyInstance(
                Connection.class.getClassLoader(),
                new Class<?>[] {Connection.class},
                handler);
        Ticket ticket = new Ticket(System.nanoTime(), captureStack());
        lock.lock();
        try {
            if (closed) {
                closeQuietly(raw);
                live--;
                throw new SQLException("pool is closed");
            }
            checkedOut.put(raw, ticket);
            return proxy;
        } finally {
            lock.unlock();
        }
    }

    private String captureStack() {
        if (config.leakDetectionThreshold().isZero()) {
            return "";
        }
        StringBuilder stack = new StringBuilder();
        for (StackTraceElement frame : Thread.currentThread().getStackTrace()) {
            stack.append("\n\tat ").append(frame);
        }
        return stack.toString();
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
        boolean replenish = false;
        lock.lock();
        try {
            checkedOut.remove(raw);
            if (!reusable || closed) {
                closeQuietly(raw);
                live--;
                if (!reusable && !closed) {
                    validationFailures++;
                    replenish = true;
                }
                idleAvailable.signal();
            } else {
                idle.addLast(raw);
                idleAvailable.signal();
            }
        } finally {
            lock.unlock();
        }
        if (replenish) {
            replenishTowardMin();
        }
    }

    private static void reset(Connection connection) throws SQLException {
        if (!connection.getAutoCommit()) {
            connection.rollback();
            connection.setAutoCommit(true);
        }
        if (connection.isReadOnly()) {
            connection.setReadOnly(false);
        }
        if (connection.getTransactionIsolation() != Connection.TRANSACTION_READ_COMMITTED) {
            connection.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
        }
        connection.clearWarnings();
    }

    private static void closeQuietly(Connection connection) {
        try {
            connection.close();
        } catch (SQLException ignored) {
            // The pool is already discarding this connection.
        }
    }

    private static String text(SQLException failure) {
        String message = failure.getMessage();
        if (message == null || message.isBlank()) {
            return "could not open connection pool";
        }
        return message;
    }

    /** Package-private handle so tests can close the physical connection and force a health check. */
    static final class RawAccess {

        private final Connection raw;

        private RawAccess(Connection raw) {
            this.raw = raw;
        }

        Connection raw() {
            return raw;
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
                    case "hashCode" -> Integer.valueOf(System.identityHashCode(proxy));
                    case "equals" -> Boolean.valueOf(args != null && args.length == 1 && proxy == args[0]);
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
                return Boolean.valueOf(returned.get() || raw.isClosed());
            }
            if (returned.get()) {
                throw new SQLException("connection already returned to the pool");
            }
            if ("unwrap".equals(name) || "isWrapperFor".equals(name)) {
                if (args == null || args.length != 1 || !(args[0] instanceof Class<?> type)) {
                    throw new SQLException(name);
                }
                if ("isWrapperFor".equals(name)) {
                    return Boolean.valueOf(type == RawAccess.class || type.isInstance(proxy) || raw.isWrapperFor(type));
                }
                if (type == RawAccess.class) {
                    return new RawAccess(raw);
                }
                if (type.isInstance(proxy)) {
                    return proxy;
                }
                return raw.unwrap(type);
            }
            try {
                return method.invoke(raw, args);
            } catch (InvocationTargetException wrapped) {
                Throwable cause = wrapped.getCause();
                throw cause == null ? wrapped : cause;
            }
        }
    }

    private static final class Ticket {

        private final long borrowedNanos;
        private final String stack;
        private boolean warned;

        private Ticket(long borrowedNanos, String stack) {
            this.borrowedNanos = borrowedNanos;
            this.stack = stack;
        }
    }
}
