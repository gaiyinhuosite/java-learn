package io.github.gaiyinhuosite.cache;

/** Clock used for TTL. Tests supply a fake; production uses {@link #SYSTEM}. */
@FunctionalInterface
public interface Ticker {
    long nanoTime();

    Ticker SYSTEM = System::nanoTime;
}
