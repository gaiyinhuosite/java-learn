package io.github.gaiyinhuosite.ratelimit;

/**
 * Thread-safe admission control. {@code tryAcquire} never blocks and never admits part of a
 * request: the call takes every permit or none of them.
 */
public interface RateLimiter {

    /** Equivalent to {@code tryAcquire(1)}. */
    RateLimitDecision tryAcquire();

    RateLimitDecision tryAcquire(int permits);

    /** Maximum permits a burst or one window can hold. */
    long limit();
}
