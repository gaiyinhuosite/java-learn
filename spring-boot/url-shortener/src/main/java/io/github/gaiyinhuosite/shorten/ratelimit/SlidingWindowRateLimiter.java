package io.github.gaiyinhuosite.shorten.ratelimit;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-key sliding window. A hit at time t counts while {@code now - t < window}. A denied call does
 * not record a hit, so a retry does not push the window forward. Keys do not share a budget.
 */
public final class SlidingWindowRateLimiter {

    private final int maxRequests;
    private final long windowMillis;
    private final Clock clock;
    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();

    public SlidingWindowRateLimiter(int maxRequests, Duration window, Clock clock) {
        if (maxRequests < 1) {
            throw new IllegalArgumentException("maxRequests must be positive");
        }
        if (window == null || window.isZero() || window.isNegative() || window.toMillis() < 1L) {
            throw new IllegalArgumentException("window must be at least 1ms");
        }
        if (clock == null) {
            throw new IllegalArgumentException("clock is required");
        }
        this.maxRequests = maxRequests;
        this.windowMillis = window.toMillis();
        this.clock = clock;
    }

    public RateLimitDecision tryAcquire(String key) {
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("rate limit key is required");
        }
        Window window = windows.computeIfAbsent(key, ignored -> new Window());
        synchronized (window) {
            long now = clock.millis();
            long threshold = now - windowMillis;
            ArrayDeque<Long> hits = window.hits;
            while (!hits.isEmpty() && hits.peekFirst() <= threshold) {
                hits.removeFirst();
            }
            if (hits.size() < maxRequests) {
                hits.addLast(now);
                return RateLimitDecision.allow();
            }
            long oldest = hits.peekFirst();
            return RateLimitDecision.deny(oldest + windowMillis - now);
        }
    }

    /** Drops every key. Tests call this between cases. */
    public void clear() {
        windows.clear();
    }

    private static final class Window {
        private final ArrayDeque<Long> hits = new ArrayDeque<>();
    }
}
