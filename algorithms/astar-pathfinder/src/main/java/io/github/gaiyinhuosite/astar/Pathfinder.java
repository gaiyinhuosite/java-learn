package io.github.gaiyinhuosite.astar;

/** Shortest path from {@code start} to {@code goal} on a graph with non-negative weights. */
public interface Pathfinder<N> {

    PathResult<N> find(WeightedGraph<N> graph, N start, N goal);
}
