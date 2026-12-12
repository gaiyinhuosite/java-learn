package io.github.gaiyinhuosite.scheduler;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Telemetry for one DAG execution, in task insertion order. Successful results may be null. */
public final class DagResult {

    private final List<TaskStat> tasks;
    private final Map<String, TaskStat> byId;
    private final Map<String, Object> results;

    DagResult(List<TaskStat> tasks, Map<String, Object> results) {
        this.tasks = List.copyOf(tasks);
        Map<String, TaskStat> index = new LinkedHashMap<>();
        for (TaskStat task : this.tasks) {
            index.put(task.taskId(), task);
        }
        this.byId = Collections.unmodifiableMap(index);
        this.results = Collections.unmodifiableMap(new LinkedHashMap<>(results));
    }

    public List<TaskStat> tasks() {
        return tasks;
    }

    public TaskStat task(String taskId) {
        TaskStat stat = byId.get(taskId);
        if (stat == null) {
            throw new IllegalArgumentException("unknown task \"" + taskId + "\"");
        }
        return stat;
    }

    public boolean hasResult(String taskId) {
        return results.containsKey(taskId);
    }

    public Object result(String taskId) {
        if (!results.containsKey(taskId)) {
            throw new IllegalArgumentException("no successful result for \"" + taskId + "\"");
        }
        return results.get(taskId);
    }
}
