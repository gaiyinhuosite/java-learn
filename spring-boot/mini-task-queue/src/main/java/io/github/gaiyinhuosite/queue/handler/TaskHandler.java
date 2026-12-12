package io.github.gaiyinhuosite.queue.handler;

import java.util.Map;

public interface TaskHandler {

    String type();

    Map<String, Object> execute(TaskExecution execution) throws Exception;
}
