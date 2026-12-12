package io.github.gaiyinhuosite.astar;

import java.util.Objects;

/** A directed step to {@code to} with a finite weight that is {@code >= 0}. */
public record Edge<N>(N to, double weight) {

    public Edge {
        Objects.requireNonNull(to, "to");
        if (!(weight >= 0.0) || Double.isInfinite(weight)) {
            throw new IllegalArgumentException("weight must be finite and >= 0");
        }
    }
}
