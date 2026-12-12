package io.github.gaiyinhuosite.queue.handler;

import java.util.Map;

public record TaskExecution(String taskId, String type, Map<String, Object> payload, int attempt) {
}
