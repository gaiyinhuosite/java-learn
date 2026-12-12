package io.github.gaiyinhuosite.scheduler;

/** Per-worker counters. {@code executed} counts callables that actually started. */
public record WorkerStats(int workerId, long executed, long steals, long parks) {
}
