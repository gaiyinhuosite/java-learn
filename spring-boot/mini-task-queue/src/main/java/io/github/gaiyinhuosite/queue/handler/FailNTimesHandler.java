package io.github.gaiyinhuosite.queue.handler;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.stereotype.Component;

@Component
public final class FailNTimesHandler implements TaskHandler {

    private final ConcurrentHashMap<String, AtomicInteger> executions = new ConcurrentHashMap<>();

    @Override
    public String type() {
        return TaskTypes.FAIL_N_TIMES;
    }

    @Override
    public Map<String, Object> execute(TaskExecution execution) {
        int failTimes = failTimes(execution.payload().get("failTimes"));
        int seen = executions.computeIfAbsent(execution.taskId(), id -> new AtomicInteger()).incrementAndGet();
        if (seen <= failTimes) {
            throw new IllegalStateException("simulated failure " + seen + " of " + failTimes);
        }
        executions.remove(execution.taskId());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("succeededOnExecution", seen);
        return Collections.unmodifiableMap(result);
    }

    private static int failTimes(Object raw) {
        int value;
        if (raw instanceof Integer integer) {
            value = integer.intValue();
        } else if (raw instanceof Long number) {
            if (number.longValue() > Integer.MAX_VALUE || number.longValue() < 0) {
                throw new IllegalArgumentException("failTimes must be an integer from 0 to 50");
            }
            value = number.intValue();
        } else if (raw instanceof Short number) {
            value = number.intValue();
        } else if (raw instanceof Byte number) {
            value = number.intValue();
        } else {
            throw new IllegalArgumentException("failTimes must be an integer");
        }
        if (value < 0) {
            throw new IllegalArgumentException("failTimes must be at least 0");
        }
        return value;
    }
}
