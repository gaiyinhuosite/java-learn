package io.github.gaiyinhuosite.astar;

/**
 * Estimate of the cheapest path cost from {@code from} to {@code to}.
 *
 * <p>A* and bidirectional A* need a consistent heuristic: {@code estimate(n, n) = 0}, the value
 * is finite and {@code >= 0}, and for every edge {@code u → v} of weight {@code w},
 * {@code estimate(u, goal) <= w + estimate(v, goal)}. {@link Heuristics#zero()} is consistent
 * everywhere and turns A* into Dijkstra. The grid distances are consistent for the movement they
 * name once they are scaled by the cheapest terrain cost.
 */
@FunctionalInterface
public interface Heuristic<N> {

    double estimate(N from, N to);
}
