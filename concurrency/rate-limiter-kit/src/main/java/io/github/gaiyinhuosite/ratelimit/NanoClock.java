package io.github.gaiyinhuosite.ratelimit;

/**
 * Time source for admission control. Production code uses {@link #SYSTEM}. Tests and the demo use
 * {@link ManualNanoClock} so a case can move time without sleeping.
 *
 * <p>Callers assume a monotonic clock. A step backward does not refill a token bucket or drain a
 * leaky bucket; those limiters wait until the reading catches the last update.
 */
@FunctionalInterface
public interface NanoClock {
    long nanoTime();

    NanoClock SYSTEM = System::nanoTime;
}
