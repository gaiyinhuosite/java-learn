package io.github.gaiyinhuosite.scheduler;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;

/**
 * Work-stealing pool. Each worker owns a {@link WorkStealingDeque} and treats it as a LIFO stack.
 * External {@link #submit} calls land on an injection queue. {@link #submitLocal} pushes onto the
 * calling worker's deque when the caller is one of this pool's workers, so a task can fan out to
 * the same worker and let idle workers steal the older end (FIFO).
 *
 * <p>A worker parks only after it has published {@code parked == true} and scanned again. A
 * submission publishes the task first, then unparks one parked worker. {@link LockSupport}'s
 * permit keeps that unpark from getting lost if it lands during the second scan. Shutdown sets
 * the flag under the same lock that admits tasks, then unparks everyone. Workers leave once the
 * flag is set and every admitted task has finished. Running tasks are not interrupted.
 *
 * <p>Workers are daemon threads. {@link #close()} and {@link #awaitTermination} still wait for
 * queued work; an abandoned pool does not keep the JVM alive.
 *
 * <p>Do not block a worker on a future that only this worker can run. With one worker that
 * deadlocks. {@code DagScheduler#execute} refuses to run on a worker of its own pool.
 */
public final class WorkStealingPool implements AutoCloseable {

    private static final AtomicInteger POOL_IDS = new AtomicInteger();

    private final int poolId = POOL_IDS.incrementAndGet();
    private final Worker[] workers;
    private final ConcurrentLinkedQueue<Task<?>> injector = new ConcurrentLinkedQueue<>();
    private final Object gate = new Object();
    private final AtomicInteger pending = new AtomicInteger();
    private final AtomicLong submitted = new AtomicLong();
    private final AtomicLong completed = new AtomicLong();
    private final CountDownLatch terminated;

    private volatile boolean shutdownRequested;

    private WorkStealingPool(int parallelism) {
        this.workers = new Worker[parallelism];
        this.terminated = new CountDownLatch(parallelism);
    }

    public static WorkStealingPool create(int parallelism) {
        if (parallelism < 1) {
            throw new IllegalArgumentException("parallelism must be at least 1");
        }
        WorkStealingPool pool = new WorkStealingPool(parallelism);
        pool.start();
        return pool;
    }

    /** One worker per available processor, and at least one. */
    public static WorkStealingPool create() {
        return create(Math.max(1, Runtime.getRuntime().availableProcessors()));
    }

    public int parallelism() {
        return workers.length;
    }

    public <T> TaskFuture<T> submit(Callable<T> task) {
        return enqueue(task, false);
    }

    /**
     * Prefers the calling worker's deque. From any other thread this is {@link #submit}.
     * Tasks already on a deque are the ones other workers steal.
     */
    public <T> TaskFuture<T> submitLocal(Callable<T> task) {
        return enqueue(task, true);
    }

    public void shutdown() {
        synchronized (gate) {
            shutdownRequested = true;
        }
        wakeAll();
    }

    public boolean isShutdown() {
        return shutdownRequested;
    }

    public boolean isTerminated() {
        return terminated.getCount() == 0L;
    }

    public boolean awaitTermination(long timeout, TimeUnit unit) throws InterruptedException {
        Objects.requireNonNull(unit, "unit");
        if (timeout < 0L) {
            throw new IllegalArgumentException("timeout is negative");
        }
        return terminated.await(timeout, unit);
    }

    public PoolStats stats() {
        long steals = 0L;
        long parks = 0L;
        for (Worker worker : workers) {
            steals += worker.steals.get();
            parks += worker.parks.get();
        }
        return new PoolStats(
                workers.length,
                submitted.get(),
                completed.get(),
                steals,
                parks,
                pending.get());
    }

    public List<WorkerStats> workerStats() {
        List<WorkerStats> rows = new ArrayList<>(workers.length);
        for (Worker worker : workers) {
            rows.add(new WorkerStats(
                    worker.id,
                    worker.executed.get(),
                    worker.steals.get(),
                    worker.parks.get()));
        }
        return List.copyOf(rows);
    }

    /** {@code -1} when the caller is not a worker of any pool. */
    public static int currentWorkerId() {
        Worker worker = Worker.CURRENT.get();
        return worker == null ? -1 : worker.id;
    }

    /** Steal count of the task currently running on this thread, or {@code 0}. */
    public static int currentStealCount() {
        Worker worker = Worker.CURRENT.get();
        return worker == null ? 0 : worker.runningStealCount;
    }

    boolean ownsCurrentThread() {
        Worker worker = Worker.CURRENT.get();
        return worker != null && worker.pool == this;
    }

    @Override
    public void close() {
        shutdown();
        boolean interrupted = false;
        try {
            while (!awaitTermination(1L, TimeUnit.DAYS)) {
                // A task is still running. Keep waiting until it finishes or the caller is interrupted.
            }
        } catch (InterruptedException ex) {
            interrupted = true;
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private void start() {
        for (int i = 0; i < workers.length; i++) {
            workers[i] = new Worker(this, i);
        }
        for (Worker worker : workers) {
            worker.start();
        }
    }

    private <T> TaskFuture<T> enqueue(Callable<T> task, boolean preferLocal) {
        Objects.requireNonNull(task, "task");
        Task<T> wrapper = new Task<>(task);
        synchronized (gate) {
            if (shutdownRequested) {
                throw new RejectedExecutionException("pool is shut down");
            }
            pending.incrementAndGet();
            submitted.incrementAndGet();
        }
        try {
            publish(wrapper, preferLocal);
        } catch (RuntimeException | Error failure) {
            pending.decrementAndGet();
            submitted.decrementAndGet();
            throw failure;
        }
        signalWork();
        return wrapper.future;
    }

    private void publish(Task<?> task, boolean preferLocal) {
        if (preferLocal) {
            Worker worker = Worker.CURRENT.get();
            if (worker != null && worker.pool == this && worker.deque != null) {
                worker.deque.pushBottom(task);
                return;
            }
        }
        injector.offer(task);
    }

    private void signalWork() {
        int start = ThreadLocalRandom.current().nextInt(workers.length);
        for (int i = 0; i < workers.length; i++) {
            Worker worker = workers[(start + i) % workers.length];
            if (worker.parked.compareAndSet(true, false)) {
                LockSupport.unpark(worker);
                return;
            }
        }
    }

    private void wakeAll() {
        for (Worker worker : workers) {
            worker.parked.set(false);
            LockSupport.unpark(worker);
        }
    }

    private boolean quiescent() {
        return shutdownRequested && pending.get() == 0;
    }

    private void taskFinished() {
        completed.incrementAndGet();
        if (pending.decrementAndGet() == 0 && shutdownRequested) {
            wakeAll();
        }
    }

    private static final class Task<T> {
        final Callable<T> callable;
        final TaskFuture<T> future = new TaskFuture<>();
        int stealCount;

        Task(Callable<T> callable) {
            this.callable = callable;
        }

        T call() throws Exception {
            return callable.call();
        }
    }

    private static final class Worker extends Thread {
        static final ThreadLocal<Worker> CURRENT = new ThreadLocal<>();

        final WorkStealingPool pool;
        final int id;
        final AtomicBoolean parked = new AtomicBoolean();
        final AtomicLong executed = new AtomicLong();
        final AtomicLong steals = new AtomicLong();
        final AtomicLong parks = new AtomicLong();

        volatile WorkStealingDeque<Task<?>> deque;
        int runningStealCount;

        Worker(WorkStealingPool pool, int id) {
            super("work-stealing-" + pool.poolId + "-" + id);
            this.pool = pool;
            this.id = id;
            setDaemon(true);
        }

        @Override
        public void run() {
            deque = new WorkStealingDeque<>();
            CURRENT.set(this);
            try {
                work();
            } finally {
                CURRENT.remove();
                pool.terminated.countDown();
            }
        }

        private void work() {
            while (true) {
                Task<?> task = poll();
                if (task != null) {
                    runTask(task);
                    continue;
                }
                if (pool.quiescent()) {
                    return;
                }
                parked.set(true);
                task = poll();
                if (task != null) {
                    parked.set(false);
                    runTask(task);
                    continue;
                }
                if (pool.quiescent()) {
                    parked.set(false);
                    return;
                }
                parks.incrementAndGet();
                LockSupport.park();
                parked.set(false);
                Thread.interrupted();
            }
        }

        private Task<?> poll() {
            WorkStealingDeque<Task<?>> local = deque;
            Task<?> task = local.popBottom();
            if (task != null) {
                if (local.size() > 0) {
                    pool.signalWork();
                }
                return task;
            }
            task = pool.injector.poll();
            if (task != null) {
                return task;
            }
            return steal();
        }

        private Task<?> steal() {
            int start = ThreadLocalRandom.current().nextInt(pool.workers.length);
            for (int i = 0; i < pool.workers.length; i++) {
                Worker victim = pool.workers[(start + i) % pool.workers.length];
                if (victim == this) {
                    continue;
                }
                WorkStealingDeque<Task<?>> queue = victim.deque;
                if (queue == null) {
                    continue;
                }
                Task<?> task = queue.stealTop();
                if (task != null) {
                    task.stealCount = 1;
                    steals.incrementAndGet();
                    return task;
                }
            }
            return null;
        }

        private void runTask(Task<?> task) {
            if (!task.future.tryMarkRunning()) {
                pool.taskFinished();
                return;
            }
            runningStealCount = task.stealCount;
            long start = System.nanoTime();
            try {
                Object value = invoke(task);
                succeed(task, value, id, task.stealCount, elapsed(start));
            } catch (Throwable failure) {
                task.future.completeFailure(failure, id, task.stealCount, elapsed(start));
            } finally {
                runningStealCount = 0;
                executed.incrementAndGet();
                pool.taskFinished();
            }
        }

        private static long elapsed(long start) {
            return Math.max(0L, System.nanoTime() - start);
        }

        private static <T> Object invoke(Task<T> task) throws Exception {
            return task.call();
        }

        private static <T> void succeed(Task<T> task, Object value, int workerId, int steals, long duration) {
            task.future.completeSuccess(cast(value), workerId, steals, duration);
        }

        @SuppressWarnings("unchecked")
        private static <T> T cast(Object value) {
            return (T) value;
        }
    }
}
