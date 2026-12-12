package io.github.gaiyinhuosite.ratelimit;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Deterministic comparison of the four limiters. Burst, recovery, steady traffic, and a skewed
 * window boundary are all driven by {@link ManualNanoClock}.
 *
 * <p>Usage: {@code mvn -q -DskipTests compile exec:java}
 */
public final class RateLimiterDemo {

    private static final long BURST = 10L;
    private static final Duration WINDOW = Duration.ofSeconds(1);
    private static final long STEP_NANOS = 100_000_000L;
    private static final long SKEW_FIRST_NANOS = 900_000_000L;
    private static final long SKEW_SECOND_NANOS = 1_500_000_000L;

    private RateLimiterDemo() {
    }

    public static void main(String[] args) {
        System.out.print(format(simulate()));
    }

    public static List<Row> simulate() {
        List<Row> rows = new ArrayList<>();
        rows.add(evaluate("token-bucket", clock -> TokenBucketRateLimiter.create(BURST, BURST, WINDOW, clock)));
        rows.add(evaluate("leaky-bucket", clock -> LeakyBucketRateLimiter.create(BURST, BURST, WINDOW, clock)));
        rows.add(evaluate("sliding-window-log", clock -> SlidingWindowLogRateLimiter.create(BURST, WINDOW, clock)));
        rows.add(evaluate("sliding-window-counter",
                clock -> SlidingWindowCounterRateLimiter.create(BURST, WINDOW, clock)));
        return List.copyOf(rows);
    }

    public static String format(List<Row> rows) {
        StringBuilder out = new StringBuilder();
        out.append("限流算法对照  burst=10  rate=10/s  window=1s\n");
        out.append(String.format(
                "%-22s %8s %10s %10s %10s%n",
                "algorithm", "cold/50", "next-ms", "steady/20", "skewed/10"));
        for (Row row : rows) {
            out.append(String.format(
                    "%-22s %8d %10d %10d %10d%n",
                    row.algorithm(),
                    row.coldBurst(),
                    row.nextPermitNanos() / 1_000_000L,
                    row.steady(),
                    row.skewedSecond()));
        }
        out.append("cold/50: 50 requests at t=0. next-ms: wait after that burst for one more permit.\n");
        out.append("steady/20: one request every 100ms. skewed/10: 10 at t=900ms, then 10 at t=1500ms.\n");
        out.append("令牌桶和漏桶次数相同：水位 = 容量 - 令牌。reset 的含义相反，一个攒满，一个排干。\n");
        out.append("滑动日志在 1500ms 仍记住 900ms 的 10 次，第二次放行 0。计数只给上一窗一半权重，再放 5。\n");
        out.append("稳态打在整秒边界上时，计数把上一窗算满，20 次里丢掉 1 次。\n");
        return out.toString();
    }

    private static Row evaluate(String name, Factory factory) {
        ManualNanoClock coldClock = new ManualNanoClock();
        RateLimiter coldLimiter = factory.create(coldClock);
        int cold = 0;
        long next = -1L;
        for (int i = 0; i < 50; i++) {
            RateLimitDecision decision = coldLimiter.tryAcquire();
            if (decision.allowed()) {
                cold++;
            } else if (next < 0L) {
                next = decision.retryAfterNanos();
            }
        }
        return new Row(name, cold, next, steady(factory), skewedSecond(factory));
    }

    private static int steady(Factory factory) {
        ManualNanoClock clock = new ManualNanoClock();
        RateLimiter limiter = factory.create(clock);
        int allowed = 0;
        for (int i = 0; i < 20; i++) {
            if (i > 0) {
                clock.advanceNanos(STEP_NANOS);
            }
            if (limiter.tryAcquire().allowed()) {
                allowed++;
            }
        }
        return allowed;
    }

    private static int skewedSecond(Factory factory) {
        ManualNanoClock clock = new ManualNanoClock();
        RateLimiter limiter = factory.create(clock);
        clock.advanceNanos(SKEW_FIRST_NANOS);
        for (int i = 0; i < 10; i++) {
            limiter.tryAcquire();
        }
        clock.advanceNanos(SKEW_SECOND_NANOS - SKEW_FIRST_NANOS);
        int allowed = 0;
        for (int i = 0; i < 10; i++) {
            if (limiter.tryAcquire().allowed()) {
                allowed++;
            }
        }
        return allowed;
    }

    @FunctionalInterface
    private interface Factory {
        RateLimiter create(NanoClock clock);
    }

    public record Row(String algorithm, int coldBurst, long nextPermitNanos, int steady, int skewedSecond) {
    }
}
