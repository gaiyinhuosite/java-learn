package io.github.gaiyinhuosite.queue.domain;

import java.time.Instant;

public record AttemptSnapshot(
        int number,
        Instant startedAt,
        Instant finishedAt,
        String error,
        Long nextDelayMs) {
}
