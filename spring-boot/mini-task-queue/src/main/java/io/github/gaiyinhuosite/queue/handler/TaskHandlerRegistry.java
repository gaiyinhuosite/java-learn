package io.github.gaiyinhuosite.queue.handler;

import io.github.gaiyinhuosite.queue.error.ApiException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class TaskHandlerRegistry {

    private final Map<String, TaskHandler> byType;

    public TaskHandlerRegistry(List<TaskHandler> handlers) {
        Map<String, TaskHandler> map = new LinkedHashMap<>();
        for (TaskHandler handler : handlers) {
            String type = handler.type();
            if (type == null || type.isBlank()) {
                throw new IllegalArgumentException("handler type is blank");
            }
            TaskHandler previous = map.put(type, handler);
            if (previous != null) {
                throw new IllegalArgumentException("duplicate handler type " + type);
            }
        }
        this.byType = Map.copyOf(map);
    }

    public boolean supports(String type) {
        return byType.containsKey(type);
    }

    public TaskHandler require(String type) {
        TaskHandler handler = byType.get(type);
        if (handler == null) {
            throw ApiException.validation("unknown task type " + type);
        }
        return handler;
    }
}
