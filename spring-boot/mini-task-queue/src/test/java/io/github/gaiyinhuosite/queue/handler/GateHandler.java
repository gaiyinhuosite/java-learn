package io.github.gaiyinhuosite.queue.handler;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.stereotype.Component;

@Component
public class GateHandler implements TaskHandler {

    private final AtomicInteger inFlight = new AtomicInteger();
    private final AtomicInteger maxInFlight = new AtomicInteger();
    private volatile CountDownLatch hold = new CountDownLatch(0);
    private volatile CountDownLatch entered = new CountDownLatch(0);

    public void arm(int expected) {
        inFlight.set(0);
        maxInFlight.set(0);
        hold = new CountDownLatch(1);
        entered = new CountDownLatch(expected);
    }

    public void release() {
        hold.countDown();
    }

    public boolean awaitEntered(long timeout, TimeUnit unit) throws InterruptedException {
        return entered.await(timeout, unit);
    }

    public boolean awaitIdle(long timeoutMs) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
        while (inFlight.get() > 0 && System.nanoTime() < deadline) {
            Thread.sleep(5);
        }
        return inFlight.get() == 0;
    }

    public void prepare() {
        inFlight.set(0);
        maxInFlight.set(0);
        hold = new CountDownLatch(0);
        entered = new CountDownLatch(0);
    }

    public int maxInFlight() {
        return maxInFlight.get();
    }

    @Override
    public String type() {
        return "gate";
    }

    @Override
    public Map<String, Object> execute(TaskExecution execution) throws InterruptedException {
        CountDownLatch arrived = entered;
        CountDownLatch blocked = hold;
        int now = inFlight.incrementAndGet();
        maxInFlight.accumulateAndGet(now, Math::max);
        arrived.countDown();
        try {
            if (!blocked.await(3, TimeUnit.SECONDS)) {
                throw new IllegalStateException("gate timed out");
            }
        } finally {
            inFlight.decrementAndGet();
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("passed", true);
        return Collections.unmodifiableMap(result);
    }
}
