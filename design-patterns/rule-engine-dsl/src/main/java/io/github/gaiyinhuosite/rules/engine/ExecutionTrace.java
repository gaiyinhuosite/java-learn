package io.github.gaiyinhuosite.rules.engine;

import java.util.List;
import java.util.Objects;

/**
 * Every selected rule from one evaluation, in the order the engine considered them.
 */
public record ExecutionTrace(
        ConflictMode mode,
        int generation,
        List<RuleTrace> entries,
        long elapsedNanos) {

    public ExecutionTrace {
        Objects.requireNonNull(mode, "mode");
        entries = List.copyOf(entries);
        if (elapsedNanos < 0) {
            throw new IllegalArgumentException("elapsedNanos");
        }
    }
}
