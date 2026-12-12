package io.github.gaiyinhuosite.astar;

/**
 * Grid distance estimates. Each one is multiplied by {@code minimumStepCost}, the cheapest
 * terrain cost on the map, so a cell that costs more than 1 does not make the estimate
 * inadmissible. Pass {@code 0} when some open cell is free to enter; the estimate is then zero.
 *
 * <p>Manhattan is for {@link Movement#FOUR}. On an eight-direction map it counts a diagonal as
 * 2 and overestimates {@code √2}. Euclidean and octile are consistent for both movements.
 */
public final class Heuristics {

    private Heuristics() {
    }

    public static <N> Heuristic<N> zero() {
        return (from, to) -> 0.0;
    }

    public static Heuristic<GridPoint> manhattan(double minimumStepCost) {
        double scale = scale(minimumStepCost);
        return (from, to) -> {
            requirePoint(from, to);
            int dx = Math.abs(from.x() - to.x());
            int dy = Math.abs(from.y() - to.y());
            return scale * (dx + dy);
        };
    }

    public static Heuristic<GridPoint> euclidean(double minimumStepCost) {
        double scale = scale(minimumStepCost);
        return (from, to) -> {
            requirePoint(from, to);
            return scale * Math.hypot(from.x() - to.x(), from.y() - to.y());
        };
    }

    /** {@code max(dx, dy) + (√2 - 1) * min(dx, dy)}, times {@code minimumStepCost}. */
    public static Heuristic<GridPoint> octile(double minimumStepCost) {
        double scale = scale(minimumStepCost);
        return (from, to) -> {
            requirePoint(from, to);
            int dx = Math.abs(from.x() - to.x());
            int dy = Math.abs(from.y() - to.y());
            int diagonal = Math.min(dx, dy);
            int straight = Math.max(dx, dy) - diagonal;
            return scale * (straight + diagonal * Math.sqrt(2.0));
        };
    }

    private static double scale(double minimumStepCost) {
        if (!(minimumStepCost >= 0.0) || Double.isInfinite(minimumStepCost)) {
            throw new IllegalArgumentException("minimumStepCost must be finite and >= 0");
        }
        return minimumStepCost;
    }

    private static void requirePoint(GridPoint from, GridPoint to) {
        if (from == null || to == null) {
            throw new NullPointerException("grid point");
        }
    }
}
