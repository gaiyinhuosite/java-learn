package io.github.gaiyinhuosite.queue.engine;

public record QueueSettings(int workers, long baseDelayMs, long maxDelayMs) {

    public QueueSettings {
        if (workers < 1 || workers > 64) {
            throw new IllegalArgumentException("workers must be between 1 and 64");
        }
        if (baseDelayMs < 0 || maxDelayMs < baseDelayMs || maxDelayMs > 86_400_000L) {
            throw new IllegalArgumentException(
                    "baseDelayMs and maxDelayMs must satisfy 0 <= baseDelayMs <= maxDelayMs <= 86400000");
        }
    }
}
