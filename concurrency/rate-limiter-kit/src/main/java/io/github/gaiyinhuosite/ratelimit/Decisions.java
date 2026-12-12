package io.github.gaiyinhuosite.ratelimit;

final class Decisions {

    private Decisions() {
    }

    static RateLimitDecision allow(long remaining, long limit, long resetAtNanos) {
        return new RateLimitDecision(true, remaining, 0L, limit, resetAtNanos);
    }

    static RateLimitDecision reject(long remaining, long retryAfterNanos, long limit, long resetAtNanos) {
        long retry = retryAfterNanos <= 0L ? 1L : retryAfterNanos;
        return new RateLimitDecision(false, remaining, retry, limit, resetAtNanos);
    }
}
