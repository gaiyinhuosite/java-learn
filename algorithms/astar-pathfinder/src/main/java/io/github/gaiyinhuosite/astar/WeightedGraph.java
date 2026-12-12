package io.github.gaiyinhuosite.astar;

import java.util.List;

/**
 * Weighted directed graph. Nodes are identified by {@code equals} and {@code hashCode}. Edge
 * weights are finite and {@code >= 0}; a negative weight is rejected when the edge is built.
 *
 * @param <N> node type
 */
public interface WeightedGraph<N> {

    /** Outgoing edges. Missing nodes have none. */
    List<Edge<N>> successors(N node);

    /**
     * Incoming edges, each pointing at the predecessor and carrying the original weight.
     * Bidirectional search walks these. The default fails; grids and {@link ExplicitGraph}
     * implement it.
     */
    default List<Edge<N>> predecessors(N node) {
        throw new UnsupportedOperationException("bidirectional search needs predecessors");
    }
}
