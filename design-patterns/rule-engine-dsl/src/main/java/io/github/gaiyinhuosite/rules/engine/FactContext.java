package io.github.gaiyinhuosite.rules.engine;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Facts for one evaluation, plus outputs written by actions.
 *
 * <p>Lookup walks nested maps and then public no-arg methods ({@code getX}, {@code isX}, or the
 * property name, which covers records) and public fields. A missing segment yields {@code null}
 * instead of throwing. This object is not thread-safe; each evaluation keeps its own.
 */
public final class FactContext {

    private final Map<String, Object> facts;
    private final Map<String, Object> outputs = new LinkedHashMap<>();
    private final List<String> reads = new ArrayList<>();

    private FactContext(Map<String, Object> facts) {
        this.facts = facts;
    }

    public static FactContext empty() {
        return new FactContext(Map.of());
    }

    public static FactContext of(Map<String, ?> facts) {
        if (facts == null) {
            throw new IllegalArgumentException("facts");
        }
        return new FactContext(freezeMap(facts));
    }

    public Object get(String path) {
        return resolve(split(path));
    }

    public Object resolve(List<String> segments) {
        if (segments == null || segments.isEmpty()) {
            throw new IllegalArgumentException("path");
        }
        String path = String.join(".", segments);
        reads.add(path);
        if (outputs.containsKey(path)) {
            return outputs.get(path);
        }
        Object current = facts;
        for (String segment : segments) {
            current = property(current, segment);
            if (current == null) {
                return null;
            }
        }
        return current;
    }

    public List<String> reads() {
        return List.copyOf(reads);
    }

    public void set(String path, Object value) {
        outputs.put(checked(path), value);
    }

    public void add(String path, Object value) {
        String key = checked(path);
        Object existing = outputs.get(key);
        List<Object> next = new ArrayList<>();
        if (existing instanceof List<?> list) {
            next.addAll(list);
        } else if (existing != null) {
            throw new IllegalArgumentException(key + " is not a list");
        }
        next.add(value);
        outputs.put(key, Collections.unmodifiableList(next));
    }

    public Map<String, Object> outputs() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(outputs));
    }

    private static String checked(String path) {
        if (path == null || path.isBlank()) {
            throw new IllegalArgumentException("path");
        }
        split(path);
        return path;
    }

    private static List<String> split(String path) {
        if (path == null) {
            throw new IllegalArgumentException("path");
        }
        String[] parts = path.split("\\.", -1);
        if (parts.length == 0) {
            throw new IllegalArgumentException("path");
        }
        for (String part : parts) {
            if (part.isEmpty()) {
                throw new IllegalArgumentException("path");
            }
        }
        return List.of(parts);
    }

    private static Object property(Object target, String name) {
        if (target == null) {
            return null;
        }
        if (target instanceof Map<?, ?> map) {
            return map.get(name);
        }
        String cap = Character.toUpperCase(name.charAt(0)) + name.substring(1);
        String[] names = {"get" + cap, "is" + cap, name};
        Class<?> type = target.getClass();
        for (String methodName : names) {
            Method method;
            try {
                method = type.getMethod(methodName);
            } catch (NoSuchMethodException ex) {
                continue;
            }
            if (method.getParameterCount() != 0 || method.getReturnType() == void.class) {
                continue;
            }
            try {
                return method.invoke(target);
            } catch (IllegalAccessException ex) {
                throw new EvaluationException("cannot read " + name);
            } catch (InvocationTargetException ex) {
                Throwable cause = ex.getCause() == null ? ex : ex.getCause();
                if (cause instanceof Error error) {
                    throw error;
                }
                throw new EvaluationException("cannot read " + name + ": " + cause.getMessage());
            }
        }
        try {
            Field field = type.getField(name);
            return field.get(target);
        } catch (NoSuchFieldException ex) {
            return null;
        } catch (IllegalAccessException ex) {
            throw new EvaluationException("cannot read " + name);
        }
    }

    private static Map<String, Object> freezeMap(Map<?, ?> source) {
        Map<String, Object> copy = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : source.entrySet()) {
            if (!(entry.getKey() instanceof String key)) {
                throw new IllegalArgumentException("fact keys must be strings");
            }
            copy.put(key, freezeValue(entry.getValue()));
        }
        return Collections.unmodifiableMap(copy);
    }

    private static Object freezeValue(Object value) {
        if (value instanceof Map<?, ?> map) {
            return freezeMap(map);
        }
        if (value instanceof List<?> list) {
            List<Object> copy = new ArrayList<>(list.size());
            for (Object item : list) {
                copy.add(freezeValue(item));
            }
            return Collections.unmodifiableList(copy);
        }
        return value;
    }
}
