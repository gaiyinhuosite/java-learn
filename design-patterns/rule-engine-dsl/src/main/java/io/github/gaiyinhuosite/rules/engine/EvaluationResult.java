package io.github.gaiyinhuosite.rules.engine;

import java.util.List;
import java.util.Objects;

/**
 * Rule ids whose actions ran, highest priority first, plus the audit trail.
 */
public record EvaluationResult(List<String> firedRuleIds, ExecutionTrace trace) {

    public EvaluationResult {
        firedRuleIds = List.copyOf(firedRuleIds);
        Objects.requireNonNull(trace, "trace");
    }
}
