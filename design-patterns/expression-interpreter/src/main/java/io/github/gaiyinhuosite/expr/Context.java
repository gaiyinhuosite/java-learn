package io.github.gaiyinhuosite.expr;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Variable bindings used while interpreting an expression. */
public final class Context {

    private final Map<String, Value> variables = new LinkedHashMap<>();

    public static Context empty() {
        return new Context();
    }

    public Context set(String name, Value value) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("variable name is required");
        }
        variables.put(name, value);
        return this;
    }

    public Context set(String name, long number) {
        return set(name, Value.of(number));
    }

    public Context set(String name, BigDecimal number) {
        return set(name, Value.of(number));
    }

    public Context set(String name, boolean flag) {
        return set(name, Value.of(flag));
    }

    public boolean has(String name) {
        return variables.containsKey(name);
    }

    public Value get(String name) {
        return variables.get(name);
    }

    public Map<String, Value> snapshot() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(variables));
    }
}
