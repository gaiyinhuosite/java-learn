package io.github.gaiyinhuosite.queue.engine;

public final class RetryPolicy {

    private RetryPolicy() {
    }

    /**
     * Delay before the next attempt after {@code failedAttempt} has just failed.
     * The delay is {@code baseDelayMs * 2^(failedAttempt-1)}, capped at {@code maxDelayMs}.
     */
    public static long delayMillis(int failedAttempt, long baseDelayMs, long maxDelayMs) {
        if (failedAttempt < 1) {
            throw new IllegalArgumentException("failedAttempt must be at least 1");
        }
        if (baseDelayMs < 0 || maxDelayMs < 0) {
            throw new IllegalArgumentException("delays must be zero or positive");
        }
        if (baseDelayMs == 0 || maxDelayMs == 0) {
            return 0L;
        }
        long multiplier = 1L;
        for (int exponent = 1; exponent < failedAttempt; exponent++) {
            if (multiplier > Long.MAX_VALUE / 2L) {
                return maxDelayMs;
            }
            multiplier <<= 1;
            if (baseDelayMs > maxDelayMs / multiplier) {
                return maxDelayMs;
            }
        }
        return Math.min(baseDelayMs * multiplier, maxDelayMs);
    }
}
