package io.github.gaiyinhuosite.astar;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Rectangular grid. Moving into a cell costs that cell's terrain times the step length (1, or
 * {@code √2} on a diagonal). The start cell is not charged. Blocked cells have no edges in or
 * out. Newly built cells cost {@code 1}.
 */
public final class WeightedGrid implements WeightedGraph<GridPoint> {

    private static final double DIAGONAL = Math.sqrt(2.0);

    private final int width;
    private final int height;
    private final Movement movement;
    private final double[] terrain;
    private final boolean[] blocked;

    private WeightedGrid(int width, int height, Movement movement) {
        this.width = width;
        this.height = height;
        this.movement = movement;
        this.terrain = new double[width * height];
        Arrays.fill(terrain, 1.0);
        this.blocked = new boolean[width * height];
    }

    public static WeightedGrid of(int width, int height, Movement movement) {
        if (width <= 0 || height <= 0) {
            throw new IllegalArgumentException("width and height must be positive");
        }
        if (width > Integer.MAX_VALUE / height) {
            throw new IllegalArgumentException("grid is too large");
        }
        Objects.requireNonNull(movement, "movement");
        return new WeightedGrid(width, height, movement);
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    public Movement movement() {
        return movement;
    }

    /** Unblocks {@code (x, y)} and sets the cost of entering it. */
    public WeightedGrid setTerrain(int x, int y, double cost) {
        checkInside(x, y);
        if (!(cost >= 0.0) || Double.isInfinite(cost)) {
            throw new IllegalArgumentException("terrain cost must be finite and >= 0");
        }
        int index = index(x, y);
        terrain[index] = cost;
        blocked[index] = false;
        return this;
    }

    public WeightedGrid block(int x, int y) {
        checkInside(x, y);
        blocked[index(x, y)] = true;
        return this;
    }

    public boolean blocked(int x, int y) {
        checkInside(x, y);
        return blocked[index(x, y)];
    }

    public boolean contains(int x, int y) {
        return x >= 0 && y >= 0 && x < width && y < height;
    }

    /** Enter cost of an open cell. */
    public double terrain(int x, int y) {
        checkInside(x, y);
        if (blocked[index(x, y)]) {
            throw new IllegalStateException("cell is blocked");
        }
        return terrain[index(x, y)];
    }

    /** Cheapest enter cost among open cells, or {@code 0} when every cell is blocked. */
    public double minimumTerrain() {
        double min = Double.POSITIVE_INFINITY;
        for (int i = 0; i < terrain.length; i++) {
            if (!blocked[i]) {
                min = Math.min(min, terrain[i]);
            }
        }
        return min == Double.POSITIVE_INFINITY ? 0.0 : min;
    }

    /**
     * Consistent estimate for this movement, scaled by {@link #minimumTerrain()}. Manhattan on
     * four directions, octile on eight. Call this after terrain and obstacles are in place.
     */
    public Heuristic<GridPoint> admissibleHeuristic() {
        double scale = minimumTerrain();
        if (movement == Movement.FOUR) {
            return Heuristics.manhattan(scale);
        }
        return Heuristics.octile(scale);
    }

    @Override
    public List<Edge<GridPoint>> successors(GridPoint node) {
        return links(node, true);
    }

    /**
     * Reverse of {@link #successors}. The weight stays the cost of entering {@code node}, not the
     * cost of entering the predecessor. Terrain makes those two numbers different.
     */
    @Override
    public List<Edge<GridPoint>> predecessors(GridPoint node) {
        return links(node, false);
    }

    private List<Edge<GridPoint>> links(GridPoint node, boolean forward) {
        Objects.requireNonNull(node, "node");
        int x = node.x();
        int y = node.y();
        if (!contains(x, y) || blocked[index(x, y)]) {
            return List.of();
        }
        double here = terrain[index(x, y)];
        List<Edge<GridPoint>> edges = new ArrayList<>(movement == Movement.EIGHT ? 8 : 4);
        linkCardinal(edges, x + 1, y, here, forward);
        linkCardinal(edges, x - 1, y, here, forward);
        linkCardinal(edges, x, y + 1, here, forward);
        linkCardinal(edges, x, y - 1, here, forward);
        if (movement == Movement.EIGHT) {
            linkDiagonal(edges, x, y, 1, 1, here, forward);
            linkDiagonal(edges, x, y, 1, -1, here, forward);
            linkDiagonal(edges, x, y, -1, 1, here, forward);
            linkDiagonal(edges, x, y, -1, -1, here, forward);
        }
        return List.copyOf(edges);
    }

    private void linkCardinal(List<Edge<GridPoint>> edges, int nx, int ny, double here, boolean forward) {
        if (!contains(nx, ny) || blocked[index(nx, ny)]) {
            return;
        }
        double weight = forward ? terrain[index(nx, ny)] : here;
        edges.add(new Edge<>(new GridPoint(nx, ny), weight));
    }

    private void linkDiagonal(
            List<Edge<GridPoint>> edges, int x, int y, int dx, int dy, double here, boolean forward) {
        int nx = x + dx;
        int ny = y + dy;
        if (!contains(nx, ny) || blocked[index(nx, ny)]) {
            return;
        }
        if (blocked[index(x + dx, y)] || blocked[index(x, y + dy)]) {
            return;
        }
        double weight = (forward ? terrain[index(nx, ny)] : here) * DIAGONAL;
        edges.add(new Edge<>(new GridPoint(nx, ny), weight));
    }

    private void checkInside(int x, int y) {
        if (!contains(x, y)) {
            throw new IllegalArgumentException("cell is outside the grid: " + x + "," + y);
        }
    }

    private int index(int x, int y) {
        return y * width + x;
    }
}
