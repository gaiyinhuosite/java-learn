package io.github.gaiyinhuosite.scheduler;

/** Terminal state of one node in a {@link DagScheduler} run. */
public enum TaskStatus {
    SUCCESS,
    FAILED,
    CANCELLED
}
