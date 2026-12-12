package io.github.gaiyinhuosite.queue.engine;

import io.github.gaiyinhuosite.queue.domain.AttemptSnapshot;
import io.github.gaiyinhuosite.queue.domain.NewTask;
import io.github.gaiyinhuosite.queue.domain.TaskSnapshot;
import io.github.gaiyinhuosite.queue.domain.TaskStatus;
import io.github.gaiyinhuosite.queue.error.ApiException;
import io.github.gaiyinhuosite.queue.handler.TaskExecution;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

final class TaskRecord {

    private final Object lock = new Object();
    private final String id;
    private final String type;
    private final Map<String, Object> payload;
    private final int maxAttempts;
    private final long delayMs;
    private final String idempotencyKey;
    private final long epoch;
    private final Instant createdAt;
    private final List<AttemptSnapshot> attempts = new ArrayList<>();

    private TaskStatus status = TaskStatus.PENDING;
    private int attemptCount;
    private long generation;
    private String lastError;
    private Map<String, Object> result;
    private Instant updatedAt;
    private Instant startedAt;
    private Instant finishedAt;
    private Instant nextAttemptAt;
    private Instant currentAttemptStartedAt;
    private ScheduledAttempt pending;

    private TaskRecord(String id, NewTask task, long epoch, Instant now) {
        this.id = id;
        this.type = task.type();
        this.payload = task.payload();
        this.maxAttempts = task.maxAttempts();
        this.delayMs = task.delayMs();
        this.idempotencyKey = task.idempotencyKey();
        this.epoch = epoch;
        this.createdAt = now;
        this.updatedAt = now;
    }

    static TaskRecord create(String id, NewTask task, long epoch, Instant now) {
        return new TaskRecord(id, task, epoch, now);
    }

    String id() {
        return id;
    }

    long epoch() {
        return epoch;
    }

    TaskStatus status() {
        synchronized (lock) {
            return status;
        }
    }

    boolean sameRequest(NewTask incoming) {
        synchronized (lock) {
            return type.equals(incoming.type())
                    && maxAttempts == incoming.maxAttempts()
                    && delayMs == incoming.delayMs()
                    && payload.equals(incoming.payload());
        }
    }

    TaskSnapshot snapshot() {
        synchronized (lock) {
            return new TaskSnapshot(
                    id,
                    type,
                    payload,
                    status,
                    attemptCount,
                    maxAttempts,
                    delayMs,
                    idempotencyKey,
                    lastError,
                    result,
                    createdAt,
                    updatedAt,
                    startedAt,
                    finishedAt,
                    nextAttemptAt,
                    List.copyOf(attempts));
        }
    }

    TaskExecution execution() {
        synchronized (lock) {
            return new TaskExecution(id, type, payload, attemptCount);
        }
    }

    ScheduledAttempt scheduleInitial(Instant now) {
        synchronized (lock) {
            long ready = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(delayMs);
            return scheduleLocked(now, delayMs, ready);
        }
    }

    boolean claim(long seenGeneration, long engineEpoch, Instant now) {
        synchronized (lock) {
            if (epoch != engineEpoch || generation != seenGeneration) {
                return false;
            }
            if (status != TaskStatus.PENDING && status != TaskStatus.FAILED) {
                return false;
            }
            status = TaskStatus.RUNNING;
            attemptCount++;
            currentAttemptStartedAt = now;
            if (startedAt == null) {
                startedAt = now;
            }
            updatedAt = now;
            nextAttemptAt = null;
            pending = null;
            return true;
        }
    }

    void finishSuccess(Instant now, long seenGeneration, long engineEpoch, Map<String, Object> frozenResult) {
        synchronized (lock) {
            if (epoch != engineEpoch || generation != seenGeneration || status != TaskStatus.RUNNING) {
                return;
            }
            status = TaskStatus.SUCCEEDED;
            result = frozenResult;
            lastError = null;
            finishedAt = now;
            updatedAt = now;
            nextAttemptAt = null;
            pending = null;
            Instant started = currentAttemptStartedAt == null ? now : currentAttemptStartedAt;
            attempts.add(new AttemptSnapshot(attemptCount, started, now, null, null));
        }
    }

    ScheduledAttempt finishFailure(
            Instant now,
            long seenGeneration,
            long engineEpoch,
            String error,
            long baseDelayMs,
            long maxDelayMs) {
        synchronized (lock) {
            if (epoch != engineEpoch || generation != seenGeneration || status != TaskStatus.RUNNING) {
                return null;
            }
            lastError = error;
            updatedAt = now;
            Instant started = currentAttemptStartedAt == null ? now : currentAttemptStartedAt;
            if (attemptCount >= maxAttempts) {
                status = TaskStatus.DEAD_LETTER;
                finishedAt = now;
                nextAttemptAt = null;
                pending = null;
                attempts.add(new AttemptSnapshot(attemptCount, started, now, error, null));
                return null;
            }
            long delay = RetryPolicy.delayMillis(attemptCount, baseDelayMs, maxDelayMs);
            attempts.add(new AttemptSnapshot(attemptCount, started, now, error, delay));
            long ready = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(delay);
            return scheduleLocked(now, delay, ready);
        }
    }

    ScheduledAttempt cancel(Instant now) {
        synchronized (lock) {
            if (status != TaskStatus.PENDING && status != TaskStatus.FAILED) {
                throw ApiException.conflict("task " + id + " cannot be cancelled from " + status);
            }
            status = TaskStatus.CANCELLED;
            finishedAt = now;
            updatedAt = now;
            nextAttemptAt = null;
            generation++;
            ScheduledAttempt removed = pending;
            pending = null;
            return removed;
        }
    }

    ScheduledAttempt requeue(Instant now) {
        synchronized (lock) {
            if (status != TaskStatus.DEAD_LETTER) {
                throw ApiException.conflict("task " + id + " cannot be requeued from " + status);
            }
            attemptCount = 0;
            lastError = null;
            result = null;
            finishedAt = null;
            long ready = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(delayMs);
            return scheduleLocked(now, delayMs, ready);
        }
    }

    private ScheduledAttempt scheduleLocked(Instant now, long delayMillis, long readyAtNanos) {
        generation++;
        status = attemptCount == 0 ? TaskStatus.PENDING : TaskStatus.FAILED;
        updatedAt = now;
        nextAttemptAt = now.plusMillis(delayMillis);
        ScheduledAttempt scheduled = new ScheduledAttempt(id, generation, epoch, readyAtNanos);
        pending = scheduled;
        return scheduled;
    }
}
