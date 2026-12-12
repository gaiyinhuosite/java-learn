package io.github.gaiyinhuosite.scheduler;

import java.util.List;

/**
 * The dependency graph contains a cycle. {@link #cyclePath()} is the exact cycle: each step runs
 * before the next, and the last id repeats the first. The path is only the cycle, not the walk
 * that led into it.
 */
@SuppressWarnings("serial") // cyclePath is an in-process snapshot; List is not a Serializable type
public final class CycleDetectedException extends IllegalArgumentException {

    private static final long serialVersionUID = 1L;

    private final List<String> cyclePath;

    public CycleDetectedException(List<String> cyclePath) {
        super("cycle detected: " + String.join(" -> ", cyclePath));
        if (cyclePath.size() < 2 || !cyclePath.get(0).equals(cyclePath.get(cyclePath.size() - 1))) {
            throw new IllegalArgumentException("cycle path must return to its start");
        }
        this.cyclePath = List.copyOf(cyclePath);
    }

    public List<String> cyclePath() {
        return cyclePath;
    }
}
