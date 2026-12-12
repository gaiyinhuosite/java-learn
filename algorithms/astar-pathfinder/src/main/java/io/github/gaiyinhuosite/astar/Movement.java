package io.github.gaiyinhuosite.astar;

/** How a {@link WeightedGrid} connects neighboring cells. */
public enum Movement {

    /** Up, down, left, right. Each step has length 1. */
    FOUR,

    /**
     * Cardinal steps plus diagonals. A diagonal has length {@code √2} and is allowed only when
     * both adjacent cardinal cells are free, so a path cannot cut through a blocked corner.
     */
    EIGHT
}
