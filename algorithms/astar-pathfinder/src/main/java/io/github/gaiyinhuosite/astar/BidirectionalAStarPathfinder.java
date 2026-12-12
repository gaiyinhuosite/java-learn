package io.github.gaiyinhuosite.astar;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.PriorityQueue;
import java.util.Set;

/**
 * Two A* searches, one from the start along outgoing edges and one from the goal along incoming
 * edges.
 *
 * <p>{@code μ} is the cheapest complete path found so far. Forward priority is
 * {@code g(start → n) + h(n, goal)}. Backward priority is {@code g(n → goal) + h(start, n)}:
 * the reverse search has already paid for {@code n → goal}, and {@code h(start, n)} estimates
 * what is left. The search expands the side whose open set has the smaller priority. It stops
 * when the larger of those two minimums is at least {@code μ} (Pohl, 1969). With a consistent
 * heuristic each minimum is a lower bound on the shortest path, so {@code μ} is optimal.
 * Stopping at the first node both sides have touched is not enough; that meeting can be a detour.
 */
public final class BidirectionalAStarPathfinder<N> implements Pathfinder<N> {

    private final Heuristic<N> heuristic;

    public BidirectionalAStarPathfinder(Heuristic<N> heuristic) {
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

        Search<N> forward = new Search<>();
        Search<N> backward = new Search<>();
        double full = estimate(start, goal);
        forward.cost.put(start, 0.0);
        backward.cost.put(goal, 0.0);
        forward.open.add(new Ranked<>(start, full, 0.0));
        backward.open.add(new Ranked<>(goal, full, 0.0));

        Meeting<N> meeting = new Meeting<>();
        int expanded = 0;
        while (true) {
            double forwardBound = minimumPriority(forward);
            double backwardBound = minimumPriority(backward);
            if (Math.max(forwardBound, backwardBound) >= meeting.cost) {
                break;
            }
            if (forwardBound <= backwardBound) {
                expanded += expand(graph, forward, backward, meeting, true, start, goal);
            } else {
                expanded += expand(graph, backward, forward, meeting, false, start, goal);
            }
        }
        if (meeting.node == null) {
            return new PathResult<>(false, List.of(), Double.POSITIVE_INFINITY, expanded, elapsed(started));
        }
        List<N> path = PathTraces.stitch(
                forward.parent, backward.parent, start, meeting.node, goal);
        return new PathResult<>(true, path, meeting.cost, expanded, elapsed(started));
    }

    private int expand(
            WeightedGraph<N> graph,
            Search<N> side,
            Search<N> other,
            Meeting<N> meeting,
            boolean forward,
            N start,
            N goal) {
        Ranked<N> current = side.open.poll();
        if (current == null || skip(side, current)) {
            return 0;
        }
        side.settled.add(current.node);
        List<Edge<N>> edges = forward
                ? Objects.requireNonNull(graph.successors(current.node), "successors")
                : Objects.requireNonNull(graph.predecessors(current.node), "predecessors");
        for (Edge<N> edge : edges) {
            N next = edge.to();
            if (side.settled.contains(next)) {
                continue;
            }
            double tentative = current.g + edge.weight();
            double known = side.cost.getOrDefault(next, Double.POSITIVE_INFINITY);
            if (tentative < known) {
                side.cost.put(next, tentative);
                if (!next.equals(forward ? start : goal)) {
                    side.parent.put(next, current.node);
                }
                Double opposite = other.cost.get(next);
                if (opposite != null) {
                    meeting.offer(next, tentative + opposite);
                }
                double remaining = forward ? estimate(next, goal) : estimate(start, next);
                side.open.add(new Ranked<>(next, tentative + remaining, tentative));
            }
        }
        return 1;
    }

    private static <N> boolean skip(Search<N> side, Ranked<N> current) {
        if (side.settled.contains(current.node)) {
            return true;
        }
        Double known = side.cost.get(current.node);
        return known == null || Double.compare(current.g, known) != 0;
    }

    private double estimate(N from, N to) {
        double value = heuristic.estimate(from, to);
        if (!(value >= 0.0) || Double.isInfinite(value)) {
            throw new IllegalArgumentException("heuristic must be finite and >= 0");
        }
        return value;
    }

    private static <N> double minimumPriority(Search<N> side) {
        while (!side.open.isEmpty()) {
            Ranked<N> top = side.open.peek();
            if (skip(side, top)) {
                side.open.poll();
                continue;
            }
            return top.f;
        }
        return Double.POSITIVE_INFINITY;
    }

    private static long elapsed(long started) {
        return System.nanoTime() - started;
    }

    private static final class Search<N> {
        private final Map<N, Double> cost = new HashMap<>();
        private final Map<N, N> parent = new HashMap<>();
        private final Set<N> settled = new HashSet<>();
        private final PriorityQueue<Ranked<N>> open = new PriorityQueue<>();
    }

    private static final class Meeting<N> {
        private double cost = Double.POSITIVE_INFINITY;
        private N node;

        private void offer(N candidate, double total) {
            if (total < cost) {
                cost = total;
                node = candidate;
            }
        }
    }
}
