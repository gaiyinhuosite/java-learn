package io.github.gaiyinhuosite.redis;

/**
 * Millisecond clock used for key expiry.
 *
 * <p>Production uses {@link #SYSTEM}. Tests pass a clock they can move forward, so expiry does not
 * depend on sleeping. AOF records absolute deadlines taken from this clock ({@code PEXPIREAT}). A
 * file written with one clock has to be replayed with a clock that shares the same epoch.
 */
@FunctionalInterface
public interface Clock {

    long millis();

    Clock SYSTEM = System::currentTimeMillis;
}
