package io.github.gaiyinhuosite.cron;

import java.time.Clock;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiConsumer;

/**
 * Runs cron jobs on an injected {@link Clock}.
 *
 * <p>{@link #triggerDue()} fires every job whose next time is at or before the clock and is safe
 * to call from tests: move a mutable clock, then trigger once. Each job runs at most once per
 * call. Firings that were skipped because the clock jumped are not replayed. One job's exception
 * is stored on that job and does not stop the others. The optional error handler is invoked after
 * the job returns; a handler failure is discarded.
 *
 * <p>{@link #start()} evaluates the same rule on a daemon thread. The wait uses real time for the
 * duration the clock reports, and wakes early when a job is scheduled, cancelled, or the scheduler
 * is shut down. {@link #shutdown()} stops further firings and lets an in-flight job finish.
 * {@link #close()} shuts down and waits up to 30 seconds, then interrupts the thread.
 */
public final class CronScheduler implements AutoCloseable {

    private final Clock clock;
    private final Object lock = new Object();
    private final Map<String, Job> jobs = new LinkedHashMap<>();
    private BiConsumer<ScheduledTask, Throwable> errorHandler = (task, error) -> { };
    private Thread thread;
    private boolean stopped;
    private int sequence;

    public CronScheduler() {
        this(Clock.systemDefaultZone());
    }

    public CronScheduler(Clock clock) {
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /** Replaces the handler invoked after a job throws. The default handler does nothing. */
    public void setErrorHandler(BiConsumer<ScheduledTask, Throwable> handler) {
        Objects.requireNonNull(handler, "handler");
        synchronized (lock) {
            this.errorHandler = handler;
        }
    }

    public ScheduledTask schedule(String expression, Runnable task) {
        return schedule(null, CronExpression.parse(expression), task);
    }

    public ScheduledTask schedule(CronExpression expression, Runnable task) {
        return schedule(null, expression, task);
    }

    public ScheduledTask schedule(String id, String expression, Runnable task) {
        return schedule(id, CronExpression.parse(expression), task);
    }

    /**
     * Registers a job. A null or blank id is replaced with {@code task-N}. The first fire is
     * strictly after the clock's current instant. Fails when the scheduler is shut down, the id is
     * already registered, or the expression never fires.
     */
    public ScheduledTask schedule(String id, CronExpression expression, Runnable task) {
        Objects.requireNonNull(expression, "expression");
        Objects.requireNonNull(task, "task");
        synchronized (lock) {
            if (stopped) {
                throw new IllegalStateException("调度器已关闭");
            }
            String taskId = id == null || id.isBlank() ? nextId() : id;
            if (jobs.containsKey(taskId)) {
                throw new IllegalArgumentException("任务 id 已存在: " + taskId);
            }
            ZonedDateTime fire = expression.next(ZonedDateTime.now(clock));
            Job job = new Job(taskId, expression, task, fire);
            job.handle = new Handle(job);
            jobs.put(taskId, job);
            lock.notifyAll();
            return job.handle;
        }
    }

    /** Cancels the job with this id. Returns false when there is nothing to cancel. */
    public boolean cancel(String id) {
        Objects.requireNonNull(id, "id");
        synchronized (lock) {
            Job job = jobs.get(id);
            if (job == null || job.cancelled) {
                return false;
            }
            job.cancelled = true;
            jobs.remove(id);
            lock.notifyAll();
            return true;
        }
    }

    /** How many jobs are still registered. */
    public int taskCount() {
        synchronized (lock) {
            return jobs.size();
        }
    }

    /**
     * Runs each due job once, in registration order. Returns how many jobs were invoked, including
     * those that threw. Returns 0 after {@link #shutdown()}.
     */
    public int triggerDue() {
        List<Job> due;
        synchronized (lock) {
            if (stopped) {
                return 0;
            }
            due = collectDue(ZonedDateTime.now(clock));
        }
        int ran = 0;
        for (Job job : due) {
            if (!begin(job)) {
                continue;
            }
            Throwable error = invoke(job);
            error = finish(job, error);
            if (error != null) {
                notifyHandler(job, error);
            }
            ran++;
        }
        return ran;
    }

    /** Starts the background thread. Throws when the scheduler is already started or shut down. */
    public void start() {
        synchronized (lock) {
            if (stopped) {
                throw new IllegalStateException("调度器已关闭");
            }
            if (thread != null) {
                throw new IllegalStateException("调度器已启动");
            }
            thread = new Thread(this::loop, "mini-cron");
            thread.setDaemon(true);
            thread.start();
        }
    }

    /** Stops further firings. An in-flight job is not interrupted. Idempotent. */
    public void shutdown() {
        synchronized (lock) {
            stopped = true;
            lock.notifyAll();
        }
    }

    public boolean isShutdown() {
        synchronized (lock) {
            return stopped;
        }
    }

    /**
     * Waits until the background thread has exited. Returns true immediately when {@link #start()}
     * was never called. Returns false when called from the scheduler thread, or when {@code timeout}
     * is zero and the thread is still alive.
     */
    public boolean awaitTermination(Duration timeout) throws InterruptedException {
        Objects.requireNonNull(timeout, "timeout");
        if (timeout.isNegative()) {
            throw new IllegalArgumentException("timeout 不能为负");
        }
        Thread current;
        synchronized (lock) {
            current = thread;
        }
        if (current == null || !current.isAlive() || current == Thread.currentThread()) {
            return current == null || !current.isAlive();
        }
        if (timeout.isZero()) {
            return false;
        }
        long millis = timeout.toMillis();
        current.join(Math.max(1L, millis));
        return !current.isAlive();
    }

    /** {@link #shutdown()} and wait up to 30 seconds, then interrupt the background thread. */
    @Override
    public void close() {
        shutdown();
        try {
            if (!awaitTermination(Duration.ofSeconds(30))) {
                Thread current;
                synchronized (lock) {
                    current = thread;
                }
                if (current != null && current != Thread.currentThread()) {
                    current.interrupt();
                }
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    private void loop() {
        while (true) {
            triggerDue();
            synchronized (lock) {
                if (stopped) {
                    return;
                }
                Duration wait = delayUntilNext();
                try {
                    if (wait == null) {
                        lock.wait();
                    } else if (wait.isNegative() || wait.isZero()) {
                        continue;
                    } else {
                        long millis = wait.toMillis();
                        if (wait.compareTo(Duration.ofMillis(millis)) > 0) {
                            millis++;
                        }
                        if (millis <= 0) {
                            continue;
                        }
                        lock.wait(millis);
                    }
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
    }

    private Duration delayUntilNext() {
        ZonedDateTime now = ZonedDateTime.now(clock);
        ZonedDateTime soonest = null;
        for (Job job : jobs.values()) {
            if (job.cancelled || job.nextFire == null) {
                continue;
            }
            if (soonest == null || job.nextFire.isBefore(soonest)) {
                soonest = job.nextFire;
            }
        }
        if (soonest == null) {
            return null;
        }
        return Duration.between(now.toInstant(), soonest.toInstant());
    }

    private List<Job> collectDue(ZonedDateTime now) {
        List<Job> due = new ArrayList<>();
        for (Job job : jobs.values()) {
            if (!job.cancelled && !job.running && job.nextFire != null && !job.nextFire.isAfter(now)) {
                due.add(job);
            }
        }
        return due;
    }

    private boolean begin(Job job) {
        synchronized (lock) {
            if (stopped || job.cancelled || job.running) {
                return false;
            }
            ZonedDateTime now = ZonedDateTime.now(clock);
            if (job.nextFire == null || job.nextFire.isAfter(now)) {
                return false;
            }
            job.running = true;
            return true;
        }
    }

    private static Throwable invoke(Job job) {
        try {
            job.task.run();
            return null;
        } catch (Exception ex) {
            return ex;
        }
    }

    private Throwable finish(Job job, Throwable error) {
        synchronized (lock) {
            job.running = false;
            if (job.cancelled || stopped) {
                job.lastError = error;
                return error;
            }
            try {
                job.nextFire = job.expression.next(ZonedDateTime.now(clock));
                job.lastError = error;
                return error;
            } catch (RuntimeException ex) {
                job.nextFire = null;
                if (error == null) {
                    job.lastError = ex;
                    return ex;
                }
                error.addSuppressed(ex);
                job.lastError = error;
                return error;
            }
        }
    }

    private void notifyHandler(Job job, Throwable error) {
        BiConsumer<ScheduledTask, Throwable> handler;
        synchronized (lock) {
            handler = errorHandler;
        }
        try {
            handler.accept(job.handle, error);
        } catch (Exception ignored) {
            // A broken handler must not cancel the remaining jobs.
        }
    }

    private String nextId() {
        String id;
        do {
            sequence++;
            id = "task-" + sequence;
        } while (jobs.containsKey(id));
        return id;
    }

    private static final class Job {
        private final String id;
        private final CronExpression expression;
        private final Runnable task;
        private Handle handle;
        private ZonedDateTime nextFire;
        private Throwable lastError;
        private boolean cancelled;
        private boolean running;

        private Job(String id, CronExpression expression, Runnable task, ZonedDateTime nextFire) {
            this.id = id;
            this.expression = expression;
            this.task = task;
            this.nextFire = nextFire;
        }
    }

    private final class Handle implements ScheduledTask {
        private final Job job;

        private Handle(Job job) {
            this.job = job;
        }

        @Override
        public String id() {
            return job.id;
        }

        @Override
        public CronExpression expression() {
            return job.expression;
        }

        @Override
        public boolean cancel() {
            return CronScheduler.this.cancel(job.id);
        }

        @Override
        public boolean isCancelled() {
            synchronized (lock) {
                return job.cancelled;
            }
        }

        @Override
        public Optional<ZonedDateTime> nextFireTime() {
            synchronized (lock) {
                if (job.cancelled || job.nextFire == null) {
                    return Optional.empty();
                }
                return Optional.of(job.nextFire);
            }
        }

        @Override
        public Optional<Throwable> lastError() {
            synchronized (lock) {
                return Optional.ofNullable(job.lastError);
            }
        }
    }
}
