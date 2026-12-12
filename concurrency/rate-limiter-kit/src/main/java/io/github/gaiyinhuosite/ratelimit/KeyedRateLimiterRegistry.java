package io.github.gaiyinhuosite.ratelimit;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

/**
 * One {@link RateLimiter} per key, created on first use. An entry that has not been touched for
 * {@code idleAfter} is dropped, so a large key space does not keep every limiter forever.
 *
 * <p>Replacing an idle entry builds a fresh limiter. Its previous per-key counters go away with
 * it. {@link #metrics()} keeps the registry totals either way. Per-key {@link #metrics(Object)}
 * reads whatever entry is live now, or {@link MetricsSnapshot#EMPTY} when the key is absent.
 * That read does not create a limiter.
 *
 * <p>The factory runs inside {@code ConcurrentHashMap.compute}. It must not call back into this
 * registry, and a {@code null} limiter is rejected. Idle eviction is explicit via {@link #cleanUp()}
 * plus the lazy replace on the next touch.
 */
public final class KeyedRateLimiterRegistry<K> {

    private final Supplier<? extends RateLimiter> factory;
    private final long idleTtlNanos;
    private final NanoClock clock;
    private final ConcurrentHashMap<K, Entry> map = new ConcurrentHashMap<>();
    private final AtomicLong allowedTotal = new AtomicLong();
    private final AtomicLong rejectedTotal = new AtomicLong();

    private KeyedRateLimiterRegistry(Supplier<? extends RateLimiter> factory, long idleTtlNanos, NanoClock clock) {
        this.factory = factory;
        this.idleTtlNanos = idleTtlNanos;
        this.clock = clock;
    }

    public static <K> KeyedRateLimiterRegistry<K> create(
            Supplier<? extends RateLimiter> factory, Duration idleAfter) {
        return create(factory, idleAfter, NanoClock.SYSTEM);
    }

    public static <K> KeyedRateLimiterRegistry<K> create(
            Supplier<? extends RateLimiter> factory, Duration idleAfter, NanoClock clock) {
        Objects.requireNonNull(factory, "factory");
        long idleTtlNanos = RateMath.positiveNanos(idleAfter, "idleAfter");
        RateMath.requireClock(clock);
        return new KeyedRateLimiterRegistry<>(factory, idleTtlNanos, clock);
    }

    public RateLimitDecision tryAcquire(K key) {
        return tryAcquire(key, 1);
    }

    public RateLimitDecision tryAcquire(K key, int permits) {
        Objects.requireNonNull(key, "key");
        if (permits <= 0) {
            throw new IllegalArgumentException("permits must be positive");
        }
        Entry entry = map.compute(key, (ignored, existing) -> {
            long now = clock.nanoTime();
            if (existing != null && !idle(now, existing.lastAccessNanos)) {
                existing.lastAccessNanos = now;
                return existing;
            }
            RateLimiter created = factory.get();
            if (created == null) {
                throw new IllegalArgumentException("factory returned null");
            }
            return new Entry(created, now);
        });
        RateLimitDecision decision = entry.limiter.tryAcquire(permits);
        if (decision.allowed()) {
            entry.allowed.incrementAndGet();
            allowedTotal.incrementAndGet();
        } else {
            entry.rejected.incrementAndGet();
            rejectedTotal.incrementAndGet();
        }
        return decision;
    }

    /** Totals since this registry was created, including keys that have since been evicted. */
    public MetricsSnapshot metrics() {
        return new MetricsSnapshot(allowedTotal.get(), rejectedTotal.get());
    }

    /** Live counters for {@code key}, or zeros when the key is not currently tracked. */
    public MetricsSnapshot metrics(K key) {
        Objects.requireNonNull(key, "key");
        Entry entry = map.get(key);
        if (entry == null) {
            return MetricsSnapshot.EMPTY;
        }
        return new MetricsSnapshot(entry.allowed.get(), entry.rejected.get());
    }

    public int size() {
        return map.size();
    }

    /** Drops entries whose last touch is at least {@code idleAfter} old. Returns how many left. */
    public int cleanUp() {
        List<K> keys = new ArrayList<>(map.keySet());
        Removal removal = new Removal();
        int removed = 0;
        for (K key : keys) {
            removal.removed = false;
            map.compute(key, (ignored, entry) -> {
                removal.removed = false;
                if (entry == null) {
                    return null;
                }
                if (idle(clock.nanoTime(), entry.lastAccessNanos)) {
                    removal.removed = true;
                    return null;
                }
                return entry;
            });
            if (removal.removed) {
                removed++;
            }
        }
        return removed;
    }

    private boolean idle(long now, long lastAccessNanos) {
        if (now < lastAccessNanos) {
            return false;
        }
        long elapsed = now - lastAccessNanos;
        if (elapsed < 0L) {
            return true;
        }
        return elapsed >= idleTtlNanos;
    }

    private static final class Entry {
        final RateLimiter limiter;
        final AtomicLong allowed = new AtomicLong();
        final AtomicLong rejected = new AtomicLong();
        volatile long lastAccessNanos;

        Entry(RateLimiter limiter, long now) {
            this.limiter = limiter;
            this.lastAccessNanos = now;
        }
    }

    private static final class Removal {
        boolean removed;
    }
}
