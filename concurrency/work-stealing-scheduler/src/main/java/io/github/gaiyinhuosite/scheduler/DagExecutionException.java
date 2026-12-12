package io.github.gaiyinhuosite.scheduler;

import java.util.List;
import java.util.Objects;

/**
 * A task threw, or the pool rejected it. Downstream tasks that had not started are cancelled.
 * Independent branches still run. {@link #taskId()} is the failed task that appears first in
 * insertion order when more than one failed. {@link #result()} has telemetry for every node.
 */
@SuppressWarnings("serial") // telemetry is an in-process snapshot; DagResult is not Serializable
public final class DagExecutionException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final String taskId;
    private final List<String> cancelledTaskIds;
    private final DagResult result;

    public DagExecutionException(String taskId, List<String> cancelledTaskIds, DagResult result, Throwable cause) {
        super("task \"" + taskId + "\" failed", cause);
        this.taskId = Objects.requireNonNull(taskId, "taskId");
        this.cancelledTaskIds = List.copyOf(cancelledTaskIds);
        this.result = Objects.requireNonNull(result, "result");
    }

    public String taskId() {
        return taskId;
    }

    public List<String> cancelledTaskIds() {
        return cancelledTaskIds;
    }

    public DagResult result() {
        return result;
    }
}
