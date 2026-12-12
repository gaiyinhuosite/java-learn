package io.github.gaiyinhuosite.ratelimit;

/**
 * Result of one admission attempt.
 *
 * @param allowed          whether the permits were consumed
 * @param remaining        whole permits that can still be taken immediately after this call
 * @param retryAfterNanos  zero when {@code allowed}; otherwise a positive wait until the same
 *                         request could succeed if no one else arrives
 * @param limit            configured burst or window maximum
 * @param resetAtNanos     absolute clock reading when a quiet limiter is back to a full budget
 */
public record RateLimitDecision(
        boolean allowed,
        long remaining,
        long retryAfterNanos,
        long limit,
        long resetAtNanos) {

    public RateLimitDecision {
        if (limit <= 0L) {
            throw new IllegalArgumentException("limit must be positive");
        }
        if (remaining < 0L || remaining > limit) {
            throw new IllegalArgumentException("remaining is outside 0.." + limit);
        }
        if (allowed && retryAfterNanos != 0L) {
            throw new IllegalArgumentException("allowed decisions have no retry");
        }
        if (!allowed && retryAfterNanos <= 0L) {
            throw new IllegalArgumentException("rejected decisions need a positive retry");
        }
    }
}
