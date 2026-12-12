package io.github.gaiyinhuosite.astar;

/**
 * Open-set entry. {@code f} is the priority and {@code g} is the path cost from the search
 * origin. Equal {@code f} prefers the larger {@code g}, so A* follows a shortest path toward
 * the goal instead of flooding every cell that shares the same f.
 */
final class Ranked<N> implements Comparable<Ranked<N>> {

    final N node;
    final double f;
    final double g;

    Ranked(N node, double f, double g) {
        this.node = node;
        this.f = f;
        this.g = g;
    }

    @Override
    public int compareTo(Ranked<N> other) {
        int byPriority = Double.compare(f, other.f);
        if (byPriority != 0) {
            return byPriority;
        }
        return Double.compare(other.g, g);
    }
}
