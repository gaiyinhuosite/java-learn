package io.github.gaiyinhuosite.orm;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

final class TestSessions {

    private static final AtomicInteger NEXT = new AtomicInteger();

    private TestSessions() {}

    static MiniSession open() {
        return open(1, 4, Duration.ofSeconds(3));
    }

    static MiniSession open(int minSize, int maxSize, Duration borrowTimeout) {
        return MiniSession.open(config(minSize, maxSize, borrowTimeout, Duration.ZERO));
    }

    static PoolConfig config(int minSize, int maxSize, Duration borrowTimeout, Duration leakThreshold) {
        int id = NEXT.incrementAndGet();
        return new PoolConfig(
                "jdbc:h2:mem:orm" + id + ";DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000",
                "sa",
                "",
                minSize,
                maxSize,
                borrowTimeout,
                Duration.ofSeconds(1),
                leakThreshold);
    }
}
