package io.github.gaiyinhuosite.queue.engine;

import io.github.gaiyinhuosite.queue.domain.NewTask;
import io.github.gaiyinhuosite.queue.domain.QueueStats;
import io.github.gaiyinhuosite.queue.domain.SubmitResult;
import io.github.gaiyinhuosite.queue.domain.TaskSnapshot;
import io.github.gaiyinhuosite.queue.domain.TaskStatus;
import io.github.gaiyinhuosite.queue.error.ApiException;
import io.github.gaiyinhuosite.queue.handler.TaskExecution;
import io.github.gaiyinhuosite.queue.handler.TaskHandler;
import io.github.gaiyinhuosite.queue.handler.TaskHandlerRegistry;
import io.github.gaiyinhuosite.queue.handler.TaskTypes;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.DelayQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class TaskQueueEngine implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(TaskQueueEngine.class);
    private static final Pattern TYPE = Pattern.compile(TaskTypes.TYPE_PATTERN);
    private static final Pattern IDEMPOTENCY_KEY = Pattern.compile(TaskTypes.IDEMPOTENCY_KEY_PATTERN);

    private final TaskHandlerRegistry registry;
    private final QueueSettings settings;
    private final Clock clock;
    private final ConcurrentHashMap<String, TaskRecord> tasks = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, String> idempotency = new ConcurrentHashMap<>();
    private final DelayQueue<ScheduledAttempt> queue = new DelayQueue<>();
    private final ReentrantLock lifecycle = new ReentrantLock();
    private final AtomicLong epoch = new AtomicLong();
    private final AtomicBoolean stopped = new AtomicBoolean();

    private ExecutorService pool;

    public TaskQueueEngine(TaskHandlerRegistry registry, QueueSettings settings, Clock clock) {
        this.registry = Objects.requireNonNull(registry, "registry");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public void start() {
        lifecycle.lock();
        try {
            if (stopped.get()) {
                throw new IllegalStateException("queue is shut down");
            }
            if (pool != null) {
                return;
            }
            ExecutorService created = Executors.newFixedThreadPool(settings.workers(), new WorkerFactory());
            for (int index = 0; index < settings.workers(); index++) {
                created.submit(this::runLoop);
            }
            pool = created;
        } finally {
            lifecycle.unlock();
        }
    }

    @Override
    public void close() {
        stopped.set(true);
        ExecutorService current;
        lifecycle.lock();
        try {
            current = pool;
            pool = null;
        } finally {
            lifecycle.unlock();
        }
        if (current == null) {
            return;
        }
        current.shutdownNow();
        try {
            if (!current.awaitTermination(2, TimeUnit.SECONDS)) {
                log.warn("task queue workers did not stop within 2s");
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    public SubmitResult submit(NewTask raw) {
        NewTask task = normalize(Objects.requireNonNull(raw, "task"));
        lifecycle.lock();
        try {
            if (stopped.get()) {
                throw ApiException.conflict("queue is shut down");
            }
            if (task.idempotencyKey() != null) {
                String existingId = idempotency.get(task.idempotencyKey());
                if (existingId != null) {
                    TaskRecord existing = tasks.get(existingId);
                    if (existing == null || existing.epoch() != epoch.get()) {
                        idempotency.remove(task.idempotencyKey());
                    } else if (!existing.sameRequest(task)) {
                        throw ApiException.conflict("idempotency key is already bound to a different request");
                    } else {
                        return new SubmitResult(existing.snapshot(), false);
                    }
                }
            }
            Instant now = clock.instant();
            String id = UUID.randomUUID().toString();
            TaskRecord created = TaskRecord.create(id, task, epoch.get(), now);
            tasks.put(id, created);
            if (task.idempotencyKey() != null) {
                idempotency.put(task.idempotencyKey(), id);
            }
            queue.offer(created.scheduleInitial(now));
            return new SubmitResult(created.snapshot(), true);
        } finally {
            lifecycle.unlock();
        }
    }

    public TaskSnapshot get(String id) {
        return require(id).snapshot();
    }

    public List<TaskSnapshot> list(TaskStatus status, String type) {
        String filterType = type == null || type.isBlank() ? null : type;
        long currentEpoch = epoch.get();
        List<TaskSnapshot> matched = new ArrayList<>();
        for (TaskRecord task : tasks.values()) {
            if (task.epoch() != currentEpoch) {
                continue;
            }
            TaskSnapshot snapshot = task.snapshot();
            if (status != null && snapshot.status() != status) {
                continue;
            }
            if (filterType != null && !filterType.equals(snapshot.type())) {
                continue;
            }
            matched.add(snapshot);
        }
        matched.sort(Comparator.comparing(TaskSnapshot::createdAt).thenComparing(TaskSnapshot::id));
        return List.copyOf(matched);
    }

    public QueueStats stats() {
        EnumMap<TaskStatus, Integer> counts = new EnumMap<>(TaskStatus.class);
        for (TaskStatus status : TaskStatus.values()) {
            counts.put(status, 0);
        }
        long currentEpoch = epoch.get();
        int total = 0;
        for (TaskRecord task : tasks.values()) {
            if (task.epoch() != currentEpoch) {
                continue;
            }
            counts.merge(task.status(), 1, Integer::sum);
            total++;
        }
        Map<String, Integer> byStatus = new LinkedHashMap<>();
        for (TaskStatus status : TaskStatus.values()) {
            byStatus.put(status.name(), counts.get(status));
        }
        return new QueueStats(total, Collections.unmodifiableMap(byStatus));
    }

    public TaskSnapshot cancel(String id) {
        lifecycle.lock();
        try {
            TaskRecord task = require(id);
            ScheduledAttempt removed = task.cancel(clock.instant());
            if (removed != null) {
                queue.remove(removed);
            }
            return task.snapshot();
        } finally {
            lifecycle.unlock();
        }
    }

    public TaskSnapshot requeue(String id) {
        lifecycle.lock();
        try {
            if (stopped.get()) {
                throw ApiException.conflict("queue is shut down");
            }
            TaskRecord task = require(id);
            queue.offer(task.requeue(clock.instant()));
            return task.snapshot();
        } finally {
            lifecycle.unlock();
        }
    }

    /**
     * Drops stored tasks and queued attempts. An in-flight handler may finish without being stored.
     */
    public void clear() {
        lifecycle.lock();
        try {
            epoch.incrementAndGet();
            queue.clear();
            tasks.clear();
            idempotency.clear();
        } finally {
            lifecycle.unlock();
        }
    }

    private NewTask normalize(NewTask raw) {
        if (raw.type() == null || !TYPE.matcher(raw.type()).matches()) {
            throw ApiException.validation("type must be a lowercase handler name");
        }
        if (!registry.supports(raw.type())) {
            throw ApiException.validation("unknown task type " + raw.type());
        }
        if (raw.maxAttempts() < 1 || raw.maxAttempts() > TaskTypes.MAX_ATTEMPTS) {
            throw ApiException.validation("maxAttempts must be between 1 and " + TaskTypes.MAX_ATTEMPTS);
        }
        if (raw.delayMs() < 0 || raw.delayMs() > TaskTypes.MAX_INITIAL_DELAY_MS) {
            throw ApiException.validation("delayMs must be between 0 and " + TaskTypes.MAX_INITIAL_DELAY_MS);
        }
        String key = raw.idempotencyKey();
        if (key != null && !IDEMPOTENCY_KEY.matcher(key).matches()) {
            throw ApiException.validation("idempotencyKey must be 1 to 200 letters, digits, or . _ : -");
        }
        Map<String, Object> payload = Payloads.freeze(raw.payload());
        Payloads.checkHandlerPayload(raw.type(), payload);
        return new NewTask(raw.type(), payload, raw.maxAttempts(), raw.delayMs(), key);
    }

    private TaskRecord require(String id) {
        if (id == null || id.isBlank()) {
            throw ApiException.notFound(id == null ? "" : id);
        }
        TaskRecord task = tasks.get(id);
        if (task == null || task.epoch() != epoch.get()) {
            throw ApiException.notFound(id);
        }
        return task;
    }

    private void runLoop() {
        while (!stopped.get() && !Thread.currentThread().isInterrupted()) {
            ScheduledAttempt scheduled;
            try {
                scheduled = queue.poll(200, TimeUnit.MILLISECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return;
            }
            if (scheduled == null) {
                continue;
            }
            try {
                dispatch(scheduled);
            } catch (RuntimeException ex) {
                log.warn("discarded task {} after an unexpected worker error", scheduled.taskId(), ex);
            }
        }
    }

    private void dispatch(ScheduledAttempt scheduled) {
        if (scheduled.epoch() != epoch.get()) {
            return;
        }
        TaskRecord task = tasks.get(scheduled.taskId());
        if (task == null) {
            return;
        }
        long engineEpoch = epoch.get();
        if (!task.claim(scheduled.generation(), engineEpoch, clock.instant())) {
            return;
        }
        TaskExecution execution = task.execution();
        try {
            TaskHandler handler = registry.require(execution.type());
            Map<String, Object> raw = handler.execute(execution);
            Map<String, Object> frozen = Payloads.freeze(raw == null ? Map.of() : raw);
            task.finishSuccess(clock.instant(), scheduled.generation(), epoch.get(), frozen);
        } catch (Exception ex) {
            if (ex instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            ScheduledAttempt next = task.finishFailure(
                    clock.instant(),
                    scheduled.generation(),
                    epoch.get(),
                    errorMessage(ex),
                    settings.baseDelayMs(),
                    settings.maxDelayMs());
            if (next != null && !stopped.get() && next.epoch() == epoch.get()) {
                queue.offer(next);
            }
        }
    }

    private static String errorMessage(Throwable error) {
        String message = error.getMessage();
        if (message == null || message.isBlank()) {
            message = error.getClass().getSimpleName();
        }
        StringBuilder builder = new StringBuilder();
        int limit = Math.min(message.length(), 500);
        for (int index = 0; index < limit; index++) {
            char current = message.charAt(index);
            if (current == '\n' || current == '\r' || current == '\t') {
                builder.append(' ');
            } else {
                builder.append(current);
            }
        }
        String clipped = builder.toString().trim();
        if (clipped.isEmpty()) {
            return error.getClass().getSimpleName();
        }
        return clipped;
    }

    private static final class WorkerFactory implements ThreadFactory {

        private final AtomicInteger sequence = new AtomicInteger();

        @Override
        public Thread newThread(Runnable runnable) {
            Thread thread = new Thread(runnable, "mini-task-queue-" + sequence.incrementAndGet());
            thread.setDaemon(false);
            return thread;
        }
    }
}
