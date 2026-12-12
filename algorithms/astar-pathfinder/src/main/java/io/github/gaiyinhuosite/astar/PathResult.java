package io.github.gaiyinhuosite.astar;

import java.util.List;
import java.util.Objects;

/**
 * Outcome of one search. {@code path} is empty and {@code cost} is infinite when {@code found}
 * is false. {@code expanded} counts nodes popped from the open set, not nodes merely generated.
 * A start that is already the goal expands nothing.
 */
public record PathResult<N>(boolean found, List<N> path, double cost, int expanded, long elapsedNanos) {

    public PathResult {
        Objects.requireNonNull(path, "path");
        path = List.copyOf(path);
        if (expanded < 0) {
            throw new IllegalArgumentException("expanded must be >= 0");
        }
        if (elapsedNanos < 0) {
            throw new IllegalArgumentException("elapsedNanos must be >= 0");
        }
        if (found && path.isEmpty()) {
            throw new IllegalArgumentException("a found path lists its nodes");
        }
        if (!found && !path.isEmpty()) {
            throw new IllegalArgumentException("a missing path has no nodes");
        }
    }
}
