package io.github.gaiyinhuosite.scheduler;

import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Result of a task submitted to {@link WorkStealingPool}.
 *
 * <p>{@code get} waits until the task succeeds, fails, or is cancelled. A task that has not
 * started can be cancelled. A running task is left alone: workers are shared, so interrupting one
 * would abandon whatever else that worker is responsible for. {@code mayInterruptIfRunning} is
 * therefore ignored.
 *
 * <p>The outcome fields are published with the terminal state. After {@code get} returns normally,
 * {@link #workerId()}, {@link #stealCount()} and {@link #durationNanos()} observe the values
 * recorded by the worker that ran the task. Before completion, the worker id is {@code -1}, the
 * steal count is {@code 0}, and the duration is {@code 0}.
 *
 * @param <T> result type, which may be null
 */
public final class TaskFuture<T> implements Future<T> {

    static final int PENDING = 0;
    static final int RUNNING = 1;
    static final int SUCCESS = 2;
    static final int FAILED = 3;
    static final int CANCELLED = 4;

    private final Object lock = new Object();

    private volatile int state;
    private T result;
    private Throwable error;
    private volatile int workerId = -1;
    private volatile int stealCount;
    private volatile long durationNanos;

    @Override
    public boolean cancel(boolean mayInterruptIfRunning) {
        synchronized (lock) {
            if (state != PENDING) {
                return false;
            }
            state = CANCELLED;
            lock.notifyAll();
            return true;
        }
    }

    @Override
    public boolean isCancelled() {
        return state == CANCELLED;
    }

    @Override
    public boolean isDone() {
        return state >= SUCCESS;
    }

    @Override
    public T get() throws InterruptedException, ExecutionException {
        int observed = state;
        if (observed < SUCCESS) {
            synchronized (lock) {
                while ((observed = state) < SUCCESS) {
                    lock.wait();
                }
            }
        }
        return report(observed);
    }

    @Override
    public T get(long timeout, TimeUnit unit) throws InterruptedException, ExecutionException, TimeoutException {
        Objects.requireNonNull(unit, "unit");
        if (timeout < 0L) {
            throw new IllegalArgumentException("timeout is negative");
        }
        long timeoutNanos = unit.toNanos(timeout);
        long start = System.nanoTime();
        int observed = state;
        if (observed < SUCCESS) {
            synchronized (lock) {
                while ((observed = state) < SUCCESS) {
                    long remaining = timeoutNanos - (System.nanoTime() - start);
                    if (remaining <= 0L) {
                        throw new TimeoutException();
                    }
                    long millis = TimeUnit.NANOSECONDS.toMillis(remaining);
                    int nanos = (int) (remaining % 1_000_000L);
                    if (millis == 0L && nanos == 0) {
                        throw new TimeoutException();
                    }
                    lock.wait(millis, nanos);
                }
            }
        }
        return report(observed);
    }

    /** Worker that ran the task, or {@code -1} if it never started. */
    public int workerId() {
        return workerId;
    }

    /**
     * {@code 1} when the task was taken from another worker's deque, otherwise {@code 0}.
     * External submissions are not steals.
     */
    public int stealCount() {
        return stealCount;
    }

    /** Nanoseconds spent inside the callable. Zero when the task never started. */
    public long durationNanos() {
        return durationNanos;
    }

    boolean tryMarkRunning() {
        synchronized (lock) {
            if (state != PENDING) {
                return false;
            }
            state = RUNNING;
            return true;
        }
    }

    void completeSuccess(T value, int worker, int steals, long duration) {
        synchronized (lock) {
            if (state != RUNNING) {
                return;
            }
            result = value;
            workerId = worker;
            stealCount = steals;
            durationNanos = duration;
            state = SUCCESS;
            lock.notifyAll();
        }
    }

    void completeFailure(Throwable failure, int worker, int steals, long duration) {
        synchronized (lock) {
            if (state != RUNNING) {
                return;
            }
            error = failure;
            workerId = worker;
            stealCount = steals;
            durationNanos = duration;
            state = FAILED;
            lock.notifyAll();
        }
    }

    private T report(int observed) throws ExecutionException {
        if (observed == SUCCESS) {
            return result;
        }
        if (observed == CANCELLED) {
            throw new CancellationException();
        }
        if (observed == FAILED) {
            throw new ExecutionException(error);
        }
        throw new IllegalStateException("unexpected task state " + observed);
    }
}
