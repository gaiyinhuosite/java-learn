package io.github.gaiyinhuosite.astar;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.PriorityQueue;
import java.util.Set;

/**
 * A* ordered by {@code f = g + h}. With a consistent heuristic the first time a node is popped
 * its {@code g} is optimal, so nodes are not reopened. {@link Heuristics#zero()} makes this
 * Dijkstra. When several nodes share an {@code f}, the larger {@code g} is expanded first.
 */
public final class AStarPathfinder<N> implements Pathfinder<N> {

    private final Heuristic<N> heuristic;

    public AStarPathfinder(Heuristic<N> heuristic) {
        this.heuristic = Objects.requireNonNull(heuristic, "heuristic");
    }

    @Override
    public PathResult<N> find(WeightedGraph<N> graph, N start, N goal) {
        Objects.requireNonNull(graph, "graph");
        Objects.requireNonNull(start, "start");
        Objects.requireNonNull(goal, "goal");
        long started = System.nanoTime();
        if (start.equals(goal)) {
            return new PathResult<>(true, List.of(start), 0.0, 0, elapsed(started));
        }

        Map<N, Double> cost = new HashMap<>();
        Map<N, N> parent = new HashMap<>();
        Set<N> settled = new HashSet<>();
        PriorityQueue<Ranked<N>> open = new PriorityQueue<>();
        cost.put(start, 0.0);
        open.add(new Ranked<>(start, estimate(start, goal), 0.0));
        int expanded = 0;

        while (!open.isEmpty()) {
            Ranked<N> current = open.poll();
            Double knownCost = cost.get(current.node);
            if (settled.contains(current.node)
                    || knownCost == null
                    || Double.compare(current.g, knownCost) != 0) {
                continue;
            }
            settled.add(current.node);
            expanded++;
            if (current.node.equals(goal)) {
                List<N> path = PathTraces.unfold(parent, start, goal);
                return new PathResult<>(true, path, current.g, expanded, elapsed(started));
            }
            for (Edge<N> edge : successors(graph, current.node)) {
                N next = edge.to();
                if (settled.contains(next)) {
                    continue;
                }
                double tentative = current.g + edge.weight();
                double known = cost.getOrDefault(next, Double.POSITIVE_INFINITY);
                if (tentative < known) {
                    cost.put(next, tentative);
                    parent.put(next, current.node);
                    double priority = tentative + estimate(next, goal);
                    open.add(new Ranked<>(next, priority, tentative));
                }
            }
        }
        return new PathResult<>(false, List.of(), Double.POSITIVE_INFINITY, expanded, elapsed(started));
    }

    private double estimate(N from, N to) {
        double value = heuristic.estimate(from, to);
        if (!(value >= 0.0) || Double.isInfinite(value)) {
            throw new IllegalArgumentException("heuristic must be finite and >= 0");
        }
        return value;
    }

    private static <N> List<Edge<N>> successors(WeightedGraph<N> graph, N node) {
        return Objects.requireNonNull(graph.successors(node), "successors");
    }

    private static long elapsed(long started) {
        return System.nanoTime() - started;
    }
}
