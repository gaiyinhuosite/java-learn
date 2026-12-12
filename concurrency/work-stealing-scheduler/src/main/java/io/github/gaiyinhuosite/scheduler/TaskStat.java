package io.github.gaiyinhuosite.scheduler;

import java.util.Objects;

/**
 * Telemetry for one DAG node. {@code workerId} is {@code -1} and {@code durationNanos} is {@code 0}
 * when the task was cancelled before it started. {@code stealCount} is {@code 1} when a worker
 * stole the task from another worker's deque.
 */
public record TaskStat(
        String taskId,
        TaskStatus status,
        long durationNanos,
        int workerId,
        int stealCount) {

    public TaskStat {
        Objects.requireNonNull(taskId, "taskId");
        Objects.requireNonNull(status, "status");
        if (durationNanos < 0L) {
            throw new IllegalArgumentException("durationNanos is negative");
        }
        if (workerId < -1) {
            throw new IllegalArgumentException("workerId is invalid");
        }
        if (stealCount < 0) {
            throw new IllegalArgumentException("stealCount is negative");
        }
    }
}
