package io.github.gaiyinhuosite.queue.engine;

import io.github.gaiyinhuosite.queue.error.ApiException;
import io.github.gaiyinhuosite.queue.handler.TaskTypes;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class Payloads {

    private static final int MAX_DEPTH = 32;
    private static final int MAX_COLLECTION = 256;

    private Payloads() {
    }

    public static Map<String, Object> freeze(Map<String, Object> payload) {
        if (payload == null) {
            throw ApiException.validation("payload is required");
        }
        return freezeMap(payload, 1);
    }

    public static void checkHandlerPayload(String type, Map<String, Object> payload) {
        switch (type) {
            case TaskTypes.ECHO -> readOptionalInt(payload, "sleepMs", 0, 5_000);
            case TaskTypes.WEBHOOK_SIM -> checkWebhook(payload);
            case TaskTypes.FAIL_N_TIMES -> readRequiredInt(payload, "failTimes", 0, TaskTypes.MAX_ATTEMPTS);
            default -> {
                // Handlers registered outside the built-in set accept any JSON object.
            }
        }
    }

    private static void checkWebhook(Map<String, Object> payload) {
        Object raw = payload.get("url");
        if (!(raw instanceof String url) || !isHttpUrl(url)) {
            throw ApiException.validation("url must be an http or https URL");
        }
        Object fail = payload.get("fail");
        if (fail != null && !(fail instanceof Boolean)) {
            throw ApiException.validation("fail must be a boolean");
        }
    }

    private static boolean isHttpUrl(String url) {
        if (url.isBlank() || url.length() > 500) {
            return false;
        }
        if (url.indexOf(' ') >= 0 || url.indexOf('\n') >= 0 || url.indexOf('\r') >= 0) {
            return false;
        }
        return url.startsWith("https://") || url.startsWith("http://");
    }

    private static void readOptionalInt(Map<String, Object> payload, String field, long min, long max) {
        if (!payload.containsKey(field) || payload.get(field) == null) {
            return;
        }
        readInt(payload.get(field), field, min, max);
    }

    private static void readRequiredInt(Map<String, Object> payload, String field, long min, long max) {
        if (!payload.containsKey(field) || payload.get(field) == null) {
            throw ApiException.validation(field + " is required");
        }
        readInt(payload.get(field), field, min, max);
    }

    private static void readInt(Object raw, String field, long min, long max) {
        long value = strictInt(raw, field);
        if (value < min || value > max) {
            throw ApiException.validation(field + " must be between " + min + " and " + max);
        }
    }

    private static long strictInt(Object raw, String field) {
        if (raw instanceof Integer integer) {
            return integer.longValue();
        }
        if (raw instanceof Long number) {
            return number.longValue();
        }
        if (raw instanceof Short number) {
            return number.longValue();
        }
        if (raw instanceof Byte number) {
            return number.longValue();
        }
        throw ApiException.validation(field + " must be an integer");
    }

    private static Map<String, Object> freezeMap(Map<?, ?> payload, int depth) {
        if (payload.size() > MAX_COLLECTION) {
            throw ApiException.validation("payload objects are limited to " + MAX_COLLECTION + " fields");
        }
        Map<String, Object> copy = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : payload.entrySet()) {
            if (!(entry.getKey() instanceof String key) || key.isBlank()) {
                throw ApiException.validation("payload keys must be non-blank strings");
            }
            copy.put(key, freezeValue(entry.getValue(), depth));
        }
        return Collections.unmodifiableMap(copy);
    }

    private static Object freezeValue(Object value, int depth) {
        if (depth > MAX_DEPTH) {
            throw ApiException.validation("payload is nested too deeply");
        }
        if (value == null || value instanceof String || value instanceof Boolean || value instanceof Number) {
            return value;
        }
        if (value instanceof Map<?, ?> map) {
            return freezeMap(map, depth + 1);
        }
        if (value instanceof List<?> list) {
            if (list.size() > MAX_COLLECTION) {
                throw ApiException.validation("payload arrays are limited to " + MAX_COLLECTION + " items");
            }
            List<Object> copy = new ArrayList<>(list.size());
            for (Object item : list) {
                copy.add(freezeValue(item, depth + 1));
            }
            return Collections.unmodifiableList(copy);
        }
        throw ApiException.validation("payload values must be JSON objects, arrays, strings, numbers, or booleans");
    }
}
