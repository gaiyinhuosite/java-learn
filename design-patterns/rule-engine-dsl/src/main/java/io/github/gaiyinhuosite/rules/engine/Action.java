package io.github.gaiyinhuosite.rules.engine;

import java.util.Objects;

/**
 * Work a rule runs after its condition matches. Prefer {@link #named(String, Action)} so traces
 * can name the action.
 */
@FunctionalInterface
public interface Action {

    void execute(FactContext context);

    default String name() {
        return "action";
    }

    static Action named(String name, Action body) {
        Objects.requireNonNull(body, "body");
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("name");
        }
        return new NamedAction(name, body);
    }
}
