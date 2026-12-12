package io.github.gaiyinhuosite.queue.engine;

import java.util.Objects;
import java.util.concurrent.Delayed;
import java.util.concurrent.TimeUnit;

final class ScheduledAttempt implements Delayed {

    private final String taskId;
    private final long generation;
    private final long epoch;
    private final long readyAtNanos;

    ScheduledAttempt(String taskId, long generation, long epoch, long readyAtNanos) {
        this.taskId = taskId;
        this.generation = generation;
        this.epoch = epoch;
        this.readyAtNanos = readyAtNanos;
    }

    String taskId() {
        return taskId;
    }

    long generation() {
        return generation;
    }

    long epoch() {
        return epoch;
    }

    @Override
    public long getDelay(TimeUnit unit) {
        long remaining = readyAtNanos - System.nanoTime();
        return unit.convert(remaining, TimeUnit.NANOSECONDS);
    }

    @Override
    public int compareTo(Delayed other) {
        if (other == this) {
            return 0;
        }
        if (other instanceof ScheduledAttempt attempt) {
            int byTime = Long.compare(readyAtNanos, attempt.readyAtNanos);
            if (byTime != 0) {
                return byTime;
            }
            int byId = taskId.compareTo(attempt.taskId);
            if (byId != 0) {
                return byId;
            }
            int byGeneration = Long.compare(generation, attempt.generation);
            if (byGeneration != 0) {
                return byGeneration;
            }
            return Long.compare(epoch, attempt.epoch);
        }
        return Long.compare(getDelay(TimeUnit.NANOSECONDS), other.getDelay(TimeUnit.NANOSECONDS));
    }

    @Override
    public boolean equals(Object other) {
        if (other == this) {
            return true;
        }
        if (!(other instanceof ScheduledAttempt attempt)) {
            return false;
        }
        return readyAtNanos == attempt.readyAtNanos
                && generation == attempt.generation
                && epoch == attempt.epoch
                && taskId.equals(attempt.taskId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(taskId, generation, epoch, readyAtNanos);
    }
}
