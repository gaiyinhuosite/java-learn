package io.github.gaiyinhuosite.queue.handler;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public final class EchoHandler implements TaskHandler {

    @Override
    public String type() {
        return TaskTypes.ECHO;
    }

    @Override
    public Map<String, Object> execute(TaskExecution execution) throws InterruptedException {
        long sleepMs = sleepMillis(execution.payload().get("sleepMs"));
        if (sleepMs > 0) {
            Thread.sleep(sleepMs);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("echo", execution.payload());
        result.put("attempt", execution.attempt());
        return Collections.unmodifiableMap(result);
    }

    private static long sleepMillis(Object raw) {
        long value;
        if (raw == null) {
            return 0L;
        }
        if (raw instanceof Integer integer) {
            value = integer.longValue();
        } else if (raw instanceof Long number) {
            value = number.longValue();
        } else if (raw instanceof Short number) {
            value = number.longValue();
        } else if (raw instanceof Byte number) {
            value = number.longValue();
        } else {
            throw new IllegalArgumentException("sleepMs must be an integer");
        }
        if (value < 0) {
            throw new IllegalArgumentException("sleepMs must be at least 0");
        }
        return Math.min(value, 5_000L);
    }
}
