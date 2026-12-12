package io.github.gaiyinhuosite.queue.domain;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public record TaskSnapshot(
        String id,
        String type,
        Map<String, Object> payload,
        TaskStatus status,
        int attemptCount,
        int maxAttempts,
        long delayMs,
        String idempotencyKey,
        String lastError,
        Map<String, Object> result,
        Instant createdAt,
        Instant updatedAt,
        Instant startedAt,
        Instant finishedAt,
        Instant nextAttemptAt,
        List<AttemptSnapshot> attempts) {
}
