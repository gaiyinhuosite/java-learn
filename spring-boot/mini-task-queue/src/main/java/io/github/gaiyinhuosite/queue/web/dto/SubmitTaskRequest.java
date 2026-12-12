package io.github.gaiyinhuosite.queue.web.dto;

import io.github.gaiyinhuosite.queue.handler.TaskTypes;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.util.Map;

public record SubmitTaskRequest(
        @NotBlank(message = "type is required")
        @Pattern(regexp = TaskTypes.TYPE_PATTERN, message = "type must be a lowercase handler name")
        String type,

        @NotNull(message = "payload is required")
        Map<String, Object> payload,

        @NotNull(message = "maxAttempts is required")
        @Min(value = 1, message = "maxAttempts must be at least 1")
        @Max(value = TaskTypes.MAX_ATTEMPTS, message = "maxAttempts must be at most 50")
        Integer maxAttempts,

        @Min(value = 0, message = "delayMs must be at least 0")
        @Max(value = TaskTypes.MAX_INITIAL_DELAY_MS, message = "delayMs must be at most 60000")
        Long delayMs,

        @Pattern(
                regexp = TaskTypes.IDEMPOTENCY_KEY_PATTERN,
                message = "idempotencyKey must be 1 to 200 letters, digits, or . _ : -")
        String idempotencyKey) {
}
