package io.github.gaiyinhuosite.queue.handler;

import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public final class WebhookSimHandler implements TaskHandler {

    @Override
    public String type() {
        return TaskTypes.WEBHOOK_SIM;
    }

    @Override
    public Map<String, Object> execute(TaskExecution execution) {
        Object rawUrl = execution.payload().get("url");
        if (!(rawUrl instanceof String url) || url.isBlank()) {
            throw new IllegalArgumentException("url is required");
        }
        if (Boolean.TRUE.equals(execution.payload().get("fail"))) {
            throw new IllegalStateException("webhook-sim rejected the delivery");
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("url", url);
        result.put("status", 202);
        result.put("attempt", execution.attempt());
        result.put("simulated", true);
        return Map.copyOf(result);
    }
}
