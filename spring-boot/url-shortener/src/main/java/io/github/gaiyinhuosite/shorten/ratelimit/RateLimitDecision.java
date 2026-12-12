package io.github.gaiyinhuosite.shorten.ratelimit;

public record RateLimitDecision(boolean allowed, long retryAfterMillis) {

    public RateLimitDecision {
        if (allowed) {
            retryAfterMillis = 0L;
        } else if (retryAfterMillis < 1L) {
            retryAfterMillis = 1L;
        }
    }

    public static RateLimitDecision allow() {
        return new RateLimitDecision(true, 0L);
    }

    public static RateLimitDecision deny(long retryAfterMillis) {
        return new RateLimitDecision(false, retryAfterMillis);
    }
}
