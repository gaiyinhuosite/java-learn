package io.github.gaiyinhuosite.queue.domain;

import java.util.Map;

public record NewTask(
        String type,
        Map<String, Object> payload,
        int maxAttempts,
        long delayMs,
        String idempotencyKey) {
}
