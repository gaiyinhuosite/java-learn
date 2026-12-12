package io.github.gaiyinhuosite.rules.engine;

import io.github.gaiyinhuosite.rules.Expressions;
import io.github.gaiyinhuosite.rules.ast.Expr;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * One immutable rule: a compiled condition, a priority, an optional group, tags, and actions.
 * A larger priority runs first. Equal priorities keep insertion order.
 */
public record Rule(
        String id,
        String name,
        int priority,
        String group,
        List<String> tags,
        String expression,
        Expr condition,
        List<Action> actions) {

    public Rule {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("id");
        }
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("name");
        }
        if (group != null && group.isBlank()) {
            throw new IllegalArgumentException("group");
        }
        if (expression == null || expression.isBlank()) {
            throw new IllegalArgumentException("expression");
        }
        Objects.requireNonNull(condition, "condition");
        tags = List.copyOf(tags);
        actions = List.copyOf(actions);
        for (String tag : tags) {
            if (tag.isBlank()) {
                throw new IllegalArgumentException("tag");
            }
        }
    }

    public static Builder builder(String id) {
        return new Builder(id);
    }

    public static final class Builder {

        private final String id;
        private String name;
        private int priority;
        private String group;
        private final Set<String> tags = new LinkedHashSet<>();
        private String expression;
        private Expr condition;
        private final List<Action> actions = new ArrayList<>();

        private Builder(String id) {
            if (id == null || id.isBlank()) {
                throw new IllegalArgumentException("id");
            }
            this.id = id;
        }

        public Builder name(String name) {
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("name");
            }
            this.name = name;
            return this;
        }

        public Builder priority(int priority) {
            this.priority = priority;
            return this;
        }

        public Builder group(String group) {
            if (group == null || group.isBlank()) {
                throw new IllegalArgumentException("group");
            }
            this.group = group;
            return this;
        }

        public Builder tags(String... tags) {
            for (String tag : tags) {
                if (tag == null || tag.isBlank()) {
                    throw new IllegalArgumentException("tag");
                }
                this.tags.add(tag);
            }
            return this;
        }

        public Builder when(String expression) {
            this.expression = Objects.requireNonNull(expression, "expression");
            this.condition = Expressions.compile(expression);
            return this;
        }

        public Builder then(Action... actions) {
            for (Action action : actions) {
                this.actions.add(Objects.requireNonNull(action, "action"));
            }
            return this;
        }

        public Rule build() {
            if (condition == null) {
                throw new IllegalArgumentException("condition");
            }
            String resolved = name == null ? id : name;
            return new Rule(id, resolved, priority, group, List.copyOf(tags), expression, condition, List.copyOf(actions));
        }
    }
}
