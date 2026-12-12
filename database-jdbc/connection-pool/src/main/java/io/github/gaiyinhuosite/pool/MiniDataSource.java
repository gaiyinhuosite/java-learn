package io.github.gaiyinhuosite.pool;

import java.io.PrintWriter;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.sql.SQLTimeoutException;
import java.sql.Statement;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.sql.DataSource;

/**
 * Bounded pool of physical JDBC connections. Implements {@link DataSource}: {@link #getConnection()}
 * borrows, and {@code close} on that handle returns the connection instead of closing it.
 *
 * <p>Before a connection is idle again the pool rolls back an open transaction, turns auto-commit
 * on, clears read-only, and sets isolation back to read committed. A later call on the returned
 * handle throws {@link SQLException}. Closing the handle twice returns the connection once.
 *
 * <p>Borrow validates with {@link Connection#isValid(int)} or {@link PoolConfig#validationQuery()}.
 * A dead idle connection is dropped and replaced. The checkout lock is fair, so a thread already
 * queued is served before one that arrives later.
 *
 * <p>A daemon housekeeper evicts idle connections past {@code idleTimeoutMs} while leaving
 * {@code minIdle} in the pool, retires connections past {@code maxLifetimeMs}, opens connections
 * until {@code minIdle} are idle, and reports a checkout that outlives
 * {@code leakDetectionThresholdMs}. The report is one log line plus the optional
 * {@link LeakListener}, and it includes the stack captured at borrow. Each checkout is reported
 * once. Zero turns the matching check off.
 */
public final class MiniDataSource implements DataSource, AutoCloseable {

    private static final Logger LOG = Logger.getLogger(MiniDataSource.class.getName());
    private static final AtomicInteger HOUSEKEEPER_IDS = new AtomicInteger();
    private static final int VALIDATION_TIMEOUT_SECONDS = 1;
    private static final StackTraceElement[] NO_STACK = new StackTraceElement[0];

    private final PoolConfig config;
    private final ReentrantLock lock = new ReentrantLock(true);
    private final Condition available = lock.newCondition();
    private final ArrayDeque<Slot> idle = new ArrayDeque<>();
    private final Set<Slot> active = new HashSet<>();

    private final long configuredTimeoutMs;
    private volatile long connectionTimeoutMs;
    private volatile int loginTimeoutSeconds;
    private volatile PrintWriter logWriter;
    private volatile boolean closed;
    private volatile Thread housekeeperThread;

    private int live;
    private int waitingThreads;
    private long totalBorrowed;
    private long totalCreated;
    private long totalEvicted;
    private long leakCount;

    private MiniDataSource(PoolConfig config) {
        this.config = config;
        this.configuredTimeoutMs = config.connectionTimeoutMs();
        this.connectionTimeoutMs = config.connectionTimeoutMs();
    }

    /**
     * Opens {@code minIdle} connections, then starts the housekeeper. A failure closes anything
     * already opened and throws the original exception.
     */
    public static MiniDataSource open(PoolConfig config) throws SQLException {
        Objects.requireNonNull(config, "config");
        MiniDataSource source = new MiniDataSource(config);
        try {
            source.fillMinIdle();
            source.startHousekeeper();
            return source;
        } catch (Throwable failure) {
            source.close();
            if (failure instanceof SQLException sql) {
                throw sql;
            }
            if (failure instanceof Error error) {
                throw error;
            }
            if (failure instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new SQLException(failure.getMessage(), failure);
        }
    }

    @Override
    public Connection getConnection() throws SQLException {
        long timeoutMs = connectionTimeoutMs;
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
        StackTraceElement[] stack = captureStack();
        String threadName = Thread.currentThread().getName();
        int rejected = 0;
        int rejectLimit = config.maxPoolSize() + 1;
        while (true) {
            Slot idleSlot = awaitIdleOrReserve(deadline, timeoutMs);
            Slot slot;
            if (idleSlot == null) {
                slot = openReserved();
            } else if (pastMaxLifetime(idleSlot, System.nanoTime()) || !validate(idleSlot.physical)) {
                drop(idleSlot);
                rejected++;
                if (rejected > rejectLimit) {
                    throw new SQLException("connection validation failed repeatedly");
                }
                continue;
            } else {
                slot = idleSlot;
            }
            return handOut(slot, stack, threadName);
        }
    }

    @Override
    public Connection getConnection(String username, String password) throws SQLException {
        if (username == null || password == null) {
            throw new SQLException("username and password are required");
        }
        if (!username.equals(config.username()) || !password.equals(config.password())) {
            throw new SQLException("credentials do not match the pool configuration");
        }
        return getConnection();
    }

    public PoolStats stats() {
        lock.lock();
        try {
            return new PoolStats(
                    live,
                    active.size(),
                    idle.size(),
                    waitingThreads,
                    totalBorrowed,
                    totalCreated,
                    totalEvicted,
                    leakCount);
        } finally {
            lock.unlock();
        }
    }

    @Override
    public void close() {
        List<Connection> toClose = new ArrayList<>();
        Thread worker;
        lock.lock();
        try {
            if (closed) {
                return;
            }
            closed = true;
            worker = housekeeperThread;
            Slot slot;
            while ((slot = idle.pollFirst()) != null) {
                toClose.add(slot.physical);
                live--;
            }
            available.signalAll();
        } finally {
            lock.unlock();
        }
        for (Connection connection : toClose) {
            closeQuietly(connection);
        }
        if (worker != null) {
            worker.interrupt();
            try {
                worker.join(2_000L);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    @Override
    public PrintWriter getLogWriter() {
        return logWriter;
    }

    @Override
    public void setLogWriter(PrintWriter out) {
        this.logWriter = out;
    }

    /**
     * A positive value replaces {@link PoolConfig#connectionTimeoutMs()} with that many seconds.
     * Zero restores the configured millisecond timeout. {@link #getLoginTimeout()} stays 0 until
     * this is called, including when the configured timeout is shorter than one second.
     */
    @Override
    public void setLoginTimeout(int seconds) throws SQLException {
        if (seconds < 0) {
            throw new SQLException("login timeout must be >= 0");
        }
        this.loginTimeoutSeconds = seconds;
        if (seconds == 0) {
            this.connectionTimeoutMs = configuredTimeoutMs;
        } else {
            this.connectionTimeoutMs = seconds * 1_000L;
        }
    }

    @Override
    public int getLoginTimeout() {
        return loginTimeoutSeconds;
    }

    @Override
    public Logger getParentLogger() throws SQLFeatureNotSupportedException {
        return LOG;
    }

    @Override
    public <T> T unwrap(Class<T> iface) throws SQLException {
        Objects.requireNonNull(iface, "iface");
        if (iface.isInstance(this)) {
            return iface.cast(this);
        }
        throw new SQLException("not a wrapper for " + iface.getName());
    }

    @Override
    public boolean isWrapperFor(Class<?> iface) throws SQLException {
        Objects.requireNonNull(iface, "iface");
        return iface.isInstance(this);
    }

    boolean housekeeperAlive() {
        Thread thread = housekeeperThread;
        return thread != null && thread.isAlive();
    }

    boolean housekeeperIsDaemon() {
        Thread thread = housekeeperThread;
        return thread != null && thread.isDaemon();
    }

    private void fillMinIdle() throws SQLException {
        for (int created = 0; created < config.minIdle(); created++) {
            reserveOne();
            parkIdle(openReserved());
        }
    }

    private void startHousekeeper() {
        long periodMs = config.housekeepingEveryMs();
        Thread thread = new Thread(
                () -> runHousekeeper(periodMs),
                "mini-pool-housekeeper-" + HOUSEKEEPER_IDS.incrementAndGet());
        thread.setDaemon(true);
        housekeeperThread = thread;
        thread.start();
    }

    private void runHousekeeper(long periodMs) {
        while (!Thread.currentThread().isInterrupted()) {
            try {
                Thread.sleep(periodMs);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return;
            }
            if (closed) {
                return;
            }
            try {
                maintain();
            } catch (RuntimeException failure) {
                LOG.log(Level.WARNING, "housekeeper iteration failed", failure);
            }
        }
    }

    private void maintain() {
        List<Connection> doomed = new ArrayList<>();
        List<LeakInfo> leaks = new ArrayList<>();
        int toCreate;
        lock.lock();
        try {
            if (closed) {
                return;
            }
            long now = System.nanoTime();
            evictMaxLifetime(now, doomed);
            evictIdle(now, doomed);
            collectLeaks(now, leaks);
            int deficit = config.minIdle() - idle.size();
            int room = config.maxPoolSize() - live;
            toCreate = Math.max(0, Math.min(deficit, room));
            live += toCreate;
        } finally {
            lock.unlock();
        }
        for (Connection connection : doomed) {
            closeQuietly(connection);
        }
        reportLeaks(leaks);
        for (int i = 0; i < toCreate; i++) {
            try {
                parkIdle(openReserved());
            } catch (SQLException failure) {
                LOG.log(Level.WARNING, "failed to replenish idle connection", failure);
            }
        }
    }

    private void evictMaxLifetime(long now, List<Connection> doomed) {
        long lifetime = config.maxLifetimeMs();
        if (lifetime <= 0L) {
            return;
        }
        Iterator<Slot> it = idle.iterator();
        while (it.hasNext()) {
            Slot slot = it.next();
            if (elapsedMillis(slot.createdNanos, now) >= lifetime) {
                it.remove();
                live--;
                totalEvicted++;
                doomed.add(slot.physical);
            }
        }
    }

    private void evictIdle(long now, List<Connection> doomed) {
        long idleLimit = config.idleTimeoutMs();
        if (idleLimit <= 0L) {
            return;
        }
        int surplus = idle.size() - config.minIdle();
        if (surplus <= 0) {
            return;
        }
        Iterator<Slot> it = idle.iterator();
        while (it.hasNext() && surplus > 0) {
            Slot slot = it.next();
            if (elapsedMillis(slot.lastUsedNanos, now) < idleLimit) {
                break;
            }
            it.remove();
            live--;
            totalEvicted++;
            doomed.add(slot.physical);
            surplus--;
        }
    }

    private void collectLeaks(long now, List<LeakInfo> leaks) {
        long threshold = config.leakDetectionThresholdMs();
        if (threshold <= 0L) {
            return;
        }
        for (Slot slot : active) {
            if (slot.leakReported) {
                continue;
            }
            long borrowedFor = elapsedMillis(slot.borrowedNanos, now);
            if (borrowedFor < threshold) {
                continue;
            }
            slot.leakReported = true;
            leakCount++;
            String threadName = slot.borrowThread == null ? "unknown" : slot.borrowThread;
            StackTraceElement[] stack = slot.borrowStack == null ? NO_STACK : slot.borrowStack.clone();
            leaks.add(new LeakInfo(threadName, borrowedFor, stack));
        }
    }

    private void reportLeaks(List<LeakInfo> leaks) {
        LeakListener listener = config.leakListener();
        for (LeakInfo leak : leaks) {
            LOG.warning("connection leak: borrowed for " + leak.borrowedForMs()
                    + " ms by thread " + leak.threadName()
                    + formatStack(leak.stackTrace()));
            if (listener == null) {
                continue;
            }
            try {
                listener.onLeak(leak);
            } catch (RuntimeException failure) {
                LOG.log(Level.WARNING, "leak listener failed", failure);
            }
        }
    }

    private Slot awaitIdleOrReserve(long deadline, long timeoutMs) throws SQLException {
        lock.lock();
        try {
            while (true) {
                if (closed) {
                    throw new SQLException("pool is closed");
                }
                Slot ready = idle.pollFirst();
                if (ready != null) {
                    return ready;
                }
                if (live < config.maxPoolSize()) {
                    live++;
                    return null;
                }
                long remaining = deadline - System.nanoTime();
                if (remaining <= 0L) {
                    throw new SQLTimeoutException("timed out after " + timeoutMs
                            + " ms waiting for a connection (size " + config.maxPoolSize() + ")");
                }
                waitingThreads++;
                try {
                    available.awaitNanos(remaining);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new SQLException("interrupted while waiting for a connection", interrupted);
                } finally {
                    waitingThreads--;
                }
            }
        } finally {
            lock.unlock();
        }
    }

    private void reserveOne() throws SQLException {
        lock.lock();
        try {
            if (closed) {
                throw new SQLException("pool is closed");
            }
            if (live >= config.maxPoolSize()) {
                throw new SQLException("pool is at capacity");
            }
            live++;
        } finally {
            lock.unlock();
        }
    }

    /** Caller already reserved a slot ({@code live} includes it). Failure releases that reservation. */
    private Slot openReserved() throws SQLException {
        Connection physical = null;
        try {
            if (closed) {
                throw new SQLException("pool is closed");
            }
            physical = DriverManager.getConnection(
                    config.jdbcUrl(), config.username(), config.password());
            physical.setAutoCommit(true);
            if (physical.isReadOnly()) {
                physical.setReadOnly(false);
            }
            if (physical.getTransactionIsolation() != Connection.TRANSACTION_READ_COMMITTED) {
                physical.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
            }
            if (!validate(physical)) {
                throw new SQLException("new connection failed validation");
            }
            Slot slot = new Slot(physical, System.nanoTime());
            physical = null;
            noteCreated();
            return slot;
        } catch (SQLException failure) {
            if (physical != null) {
                closeQuietly(physical);
            }
            releaseReservation();
            throw failure;
        } catch (RuntimeException failure) {
            if (physical != null) {
                closeQuietly(physical);
            }
            releaseReservation();
            throw failure;
        }
    }

    private void noteCreated() {
        lock.lock();
        try {
            totalCreated++;
        } finally {
            lock.unlock();
        }
    }

    private void releaseReservation() {
        lock.lock();
        try {
            live--;
            available.signal();
        } finally {
            lock.unlock();
        }
    }

    private void parkIdle(Slot slot) {
        boolean retire;
        lock.lock();
        try {
            retire = closed;
            if (!retire) {
                slot.lastUsedNanos = System.nanoTime();
                idle.addLast(slot);
                available.signal();
            } else {
                live--;
            }
        } finally {
            lock.unlock();
        }
        if (retire) {
            closeQuietly(slot.physical);
        }
    }

    private Connection handOut(Slot slot, StackTraceElement[] stack, String threadName) throws SQLException {
        Connection proxy = wrap(slot);
        boolean retire;
        lock.lock();
        try {
            retire = closed;
            if (!retire) {
                long now = System.nanoTime();
                slot.borrowedNanos = now;
                slot.lastUsedNanos = now;
                slot.borrowThread = threadName;
                slot.borrowStack = stack;
                slot.leakReported = false;
                active.add(slot);
                totalBorrowed++;
                return proxy;
            }
            live--;
        } finally {
            lock.unlock();
        }
        closeQuietly(slot.physical);
        throw new SQLException("pool is closed");
    }

    private void recycle(Slot slot) {
        boolean reusable = resetIfOpen(slot.physical);
        boolean expired = pastMaxLifetime(slot, System.nanoTime());
        boolean retire;
        lock.lock();
        try {
            active.remove(slot);
            retire = !reusable || expired || closed;
            if (!retire) {
                slot.lastUsedNanos = System.nanoTime();
                slot.borrowStack = null;
                slot.borrowThread = null;
                slot.leakReported = false;
                idle.addLast(slot);
                available.signal();
                return;
            }
            live--;
            if (!reusable || expired) {
                totalEvicted++;
            }
            available.signal();
        } finally {
            lock.unlock();
        }
        closeQuietly(slot.physical);
    }

    private void drop(Slot slot) {
        lock.lock();
        try {
            active.remove(slot);
            live--;
            totalEvicted++;
            available.signal();
        } finally {
            lock.unlock();
        }
        closeQuietly(slot.physical);
    }

    private boolean validate(Connection connection) {
        try {
            if (connection.isClosed()) {
                return false;
            }
            String query = config.validationQuery();
            if (query == null) {
                return connection.isValid(VALIDATION_TIMEOUT_SECONDS);
            }
            try (Statement statement = connection.createStatement()) {
                try {
                    statement.setQueryTimeout(VALIDATION_TIMEOUT_SECONDS);
                } catch (SQLException unsupported) {
                    LOG.log(Level.FINE, "validation query timeout not supported", unsupported);
                }
                statement.execute(query);
            }
            return true;
        } catch (SQLException failure) {
            return false;
        }
    }

    private boolean pastMaxLifetime(Slot slot, long now) {
        long lifetime = config.maxLifetimeMs();
        return lifetime > 0L && elapsedMillis(slot.createdNanos, now) >= lifetime;
    }

    private StackTraceElement[] captureStack() {
        if (config.leakDetectionThresholdMs() <= 0L) {
            return NO_STACK;
        }
        return Thread.currentThread().getStackTrace();
    }

    private Connection wrap(Slot slot) {
        InvocationHandler handler = new ReturningHandler(slot);
        return (Connection) Proxy.newProxyInstance(
                Connection.class.getClassLoader(),
                new Class<?>[] {Connection.class},
                handler);
    }

    private static boolean resetIfOpen(Connection connection) {
        try {
            if (connection.isClosed()) {
                return false;
            }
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
            return true;
        } catch (SQLException failure) {
            return false;
        }
    }

    private static void closeQuietly(Connection connection) {
        try {
            connection.close();
        } catch (SQLException ignored) {
            // The pool is already discarding this connection.
        }
    }

    private static long elapsedMillis(long startNanos, long nowNanos) {
        return TimeUnit.NANOSECONDS.toMillis(nowNanos - startNanos);
    }

    private static String formatStack(StackTraceElement[] frames) {
        StringBuilder text = new StringBuilder();
        for (StackTraceElement frame : frames) {
            text.append("\n\tat ").append(frame);
        }
        return text.toString();
    }

    /** Test hook. Closing {@link #raw()} makes the next borrow or return drop that connection. */
    static final class PhysicalConnection {

        private final Connection raw;

        private PhysicalConnection(Connection raw) {
            this.raw = raw;
        }

        Connection raw() {
            return raw;
        }
    }

    private static final class Slot {

        private final Connection physical;
        private final long createdNanos;
        private long lastUsedNanos;
        private long borrowedNanos;
        private String borrowThread;
        private StackTraceElement[] borrowStack;
        private boolean leakReported;

        private Slot(Connection physical, long createdNanos) {
            this.physical = physical;
            this.createdNanos = createdNanos;
            this.lastUsedNanos = createdNanos;
        }
    }

    private final class ReturningHandler implements InvocationHandler {

        private final Slot slot;
        private final AtomicBoolean returned = new AtomicBoolean();

        private ReturningHandler(Slot slot) {
            this.slot = slot;
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            if (method.getDeclaringClass() == Object.class) {
                return objectMethod(proxy, method, args);
            }
            String name = method.getName();
            if ("close".equals(name) && method.getParameterCount() == 0) {
                if (returned.compareAndSet(false, true)) {
                    recycle(slot);
                }
                return null;
            }
            if ("isClosed".equals(name) && method.getParameterCount() == 0) {
                if (returned.get()) {
                    return Boolean.TRUE;
                }
                return Boolean.valueOf(slot.physical.isClosed());
            }
            if (returned.get()) {
                throw new SQLException("connection already returned to the pool");
            }
            if ("unwrap".equals(name) || "isWrapperFor".equals(name)) {
                return wrapperMethod(proxy, name, args);
            }
            try {
                return method.invoke(slot.physical, args);
            } catch (InvocationTargetException wrapped) {
                Throwable cause = wrapped.getCause();
                throw cause == null ? wrapped : cause;
            }
        }

        private Object objectMethod(Object proxy, Method method, Object[] args) throws Throwable {
            return switch (method.getName()) {
                case "hashCode" -> Integer.valueOf(System.identityHashCode(proxy));
                case "equals" -> Boolean.valueOf(args != null && args.length == 1 && proxy == args[0]);
                case "toString" -> "PooledConnection@" + System.identityHashCode(proxy);
                default -> method.invoke(slot.physical, args);
            };
        }

        private Object wrapperMethod(Object proxy, String name, Object[] args) throws SQLException {
            if (args == null || args.length != 1 || !(args[0] instanceof Class<?> type)) {
                throw new SQLException(name);
            }
            if ("isWrapperFor".equals(name)) {
                return Boolean.valueOf(type == PhysicalConnection.class
                        || type.isInstance(proxy)
                        || slot.physical.isWrapperFor(type));
            }
            if (type == PhysicalConnection.class) {
                return new PhysicalConnection(slot.physical);
            }
            if (type.isInstance(proxy)) {
                return proxy;
            }
            return slot.physical.unwrap(type);
        }
    }
}
