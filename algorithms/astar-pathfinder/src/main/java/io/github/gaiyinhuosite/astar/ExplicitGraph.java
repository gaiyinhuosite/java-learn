package io.github.gaiyinhuosite.astar;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Mutable weighted digraph. Parallel edges keep the cheaper weight. Self-loops are stored and
 * then ignored by the search, because a non-negative loop never improves a path.
 */
public final class ExplicitGraph<N> implements WeightedGraph<N> {

    private final Map<N, Map<N, Double>> outgoing = new HashMap<>();
    private final Map<N, Map<N, Double>> incoming = new HashMap<>();

    public void addNode(N node) {
        Objects.requireNonNull(node, "node");
        outgoing.computeIfAbsent(node, ignored -> new HashMap<>());
        incoming.computeIfAbsent(node, ignored -> new HashMap<>());
    }

    public void addEdge(N from, N to, double weight) {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        if (!(weight >= 0.0) || Double.isInfinite(weight)) {
            throw new IllegalArgumentException("weight must be finite and >= 0");
        }
        addNode(from);
        addNode(to);
        outgoing.get(from).merge(to, weight, Math::min);
        incoming.get(to).merge(from, weight, Math::min);
    }

    @Override
    public List<Edge<N>> successors(N node) {
        return edges(outgoing, node);
    }

    @Override
    public List<Edge<N>> predecessors(N node) {
        return edges(incoming, node);
    }

    private static <N> List<Edge<N>> edges(Map<N, Map<N, Double>> adjacency, N node) {
        Objects.requireNonNull(node, "node");
        Map<N, Double> row = adjacency.get(node);
        if (row == null || row.isEmpty()) {
            return List.of();
        }
        List<Edge<N>> edges = new ArrayList<>(row.size());
        for (Map.Entry<N, Double> entry : row.entrySet()) {
            edges.add(new Edge<>(entry.getKey(), entry.getValue()));
        }
        return List.copyOf(edges);
    }
}
