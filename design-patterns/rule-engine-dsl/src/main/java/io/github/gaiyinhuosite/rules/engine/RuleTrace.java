package io.github.gaiyinhuosite.rules.engine;

import java.util.List;
import java.util.Objects;

/**
 * Audit row for one selected rule. {@code matched} is null when the rule was skipped and its
 * condition did not run. {@code elapsedNanos} is zero for a skip.
 */
public record RuleTrace(
        String ruleId,
        String name,
        int priority,
        String group,
        List<String> tags,
        String condition,
        RuleOutcome outcome,
        Boolean matched,
        List<String> actions,
        long elapsedNanos) {

    public RuleTrace {
        if (ruleId == null || ruleId.isBlank()) {
            throw new IllegalArgumentException("ruleId");
        }
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("name");
        }
        if (group != null && group.isBlank()) {
            throw new IllegalArgumentException("group");
        }
        if (condition == null) {
            throw new IllegalArgumentException("condition");
        }
        Objects.requireNonNull(outcome, "outcome");
        tags = List.copyOf(tags);
        actions = List.copyOf(actions);
        if (elapsedNanos < 0) {
            throw new IllegalArgumentException("elapsedNanos");
        }
        switch (outcome) {
            case MATCHED -> {
                if (!Boolean.TRUE.equals(matched)) {
                    throw new IllegalArgumentException("matched");
                }
            }
            case NOT_MATCHED -> {
                if (!Boolean.FALSE.equals(matched)) {
                    throw new IllegalArgumentException("matched");
                }
                if (!actions.isEmpty()) {
                    throw new IllegalArgumentException("actions");
                }
            }
            case SKIPPED -> {
                if (matched != null || !actions.isEmpty() || elapsedNanos != 0L) {
                    throw new IllegalArgumentException("skipped");
                }
            }
        }
    }
}
