package io.github.gaiyinhuosite.pool;

/**
 * Called from the housekeeper thread when a borrowed connection stays out past
 * {@link PoolConfig#leakDetectionThresholdMs()}. The callback runs without the pool lock.
 * Keep it short; an exception is logged and does not stop the housekeeper.
 */
@FunctionalInterface
public interface LeakListener {

    void onLeak(LeakInfo leak);
}
