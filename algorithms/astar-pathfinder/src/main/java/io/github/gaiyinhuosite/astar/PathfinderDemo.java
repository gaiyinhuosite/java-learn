package io.github.gaiyinhuosite.astar;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Prints three weighted maps and a comparison of how many nodes Dijkstra, A*, and bidirectional
 * A* expand to cross each one. No arguments.
 */
public final class PathfinderDemo {

    private PathfinderDemo() {
    }

    public static void main(String[] args) {
        if (args.length != 0) {
            throw new IllegalArgumentException("usage: PathfinderDemo");
        }
        System.out.println("S start   G goal   # blocked   * path   digit = cost to enter");
        System.out.println();
        openField();
        swamp();
        corridor();
    }

    private static void openField() {
        WeightedGrid grid = WeightedGrid.of(22, 8, Movement.FOUR);
        run("open field", grid, new GridPoint(0, 1), new GridPoint(21, 6));
    }

    private static void swamp() {
        WeightedGrid grid = WeightedGrid.of(21, 7, Movement.FOUR);
        for (int y = 1; y <= 5; y++) {
            for (int x = 8; x <= 12; x++) {
                grid.setTerrain(x, y, 9);
            }
        }
        run("swamp (9 is expensive)", grid, new GridPoint(1, 3), new GridPoint(19, 3));
    }

    private static void corridor() {
        WeightedGrid grid = WeightedGrid.of(24, 10, Movement.FOUR);
        blockAll(grid);
        for (int x = 0; x < grid.width(); x++) {
            grid.setTerrain(x, 8, 1);
        }
        for (int y = 1; y <= 7; y++) {
            for (int x = 1; x <= 8; x++) {
                grid.setTerrain(x, y, 1);
            }
        }
        run("corridor with a side room", grid, new GridPoint(2, 2), new GridPoint(22, 8));
    }

    private static void run(String title, WeightedGrid grid, GridPoint start, GridPoint goal) {
        double scale = grid.minimumTerrain();
        Heuristic<GridPoint> manhattan = Heuristics.manhattan(scale);
        PathResult<GridPoint> manhattanPath = new AStarPathfinder<>(manhattan).find(grid, start, goal);
        System.out.println(title);
        System.out.println(render(grid, manhattanPath.path(), start, goal));
        System.out.printf("%-20s %10s %12s %14s%n", "algorithm", "expanded", "cost", "nanos");
        report("Dijkstra", new DijkstraPathfinder<GridPoint>().find(grid, start, goal));
        report("A* zero", new AStarPathfinder<GridPoint>(Heuristics.zero()).find(grid, start, goal));
        report("A* manhattan", manhattanPath);
        report("A* euclidean", new AStarPathfinder<>(Heuristics.euclidean(scale)).find(grid, start, goal));
        report("A* octile", new AStarPathfinder<>(Heuristics.octile(scale)).find(grid, start, goal));
        report("Bidirectional A*", new BidirectionalAStarPathfinder<>(manhattan).find(grid, start, goal));
        System.out.println();
    }

    private static void report(String name, PathResult<GridPoint> result) {
        String cost = result.found() ? String.format("%.3f", result.cost()) : "inf";
        System.out.printf("%-20s %10d %12s %14d%n", name, result.expanded(), cost, result.elapsedNanos());
    }

    private static String render(
            WeightedGrid grid, List<GridPoint> path, GridPoint start, GridPoint goal) {
        Set<GridPoint> onPath = new HashSet<>(path);
        StringBuilder out = new StringBuilder();
        for (int y = 0; y < grid.height(); y++) {
            for (int x = 0; x < grid.width(); x++) {
                out.append(symbol(grid, x, y, onPath, start, goal));
            }
            out.append('\n');
        }
        return out.toString();
    }

    private static char symbol(
            WeightedGrid grid, int x, int y, Set<GridPoint> onPath, GridPoint start, GridPoint goal) {
        GridPoint point = new GridPoint(x, y);
        if (point.equals(start)) {
            return 'S';
        }
        if (point.equals(goal)) {
            return 'G';
        }
        if (onPath.contains(point)) {
            return '*';
        }
        if (grid.blocked(x, y)) {
            return '#';
        }
        double cost = grid.terrain(x, y);
        int rounded = (int) Math.rint(cost);
        if (Math.abs(cost - rounded) < 1e-9 && rounded >= 1 && rounded <= 9) {
            return rounded == 1 ? '.' : (char) ('0' + rounded);
        }
        return '+';
    }

    private static void blockAll(WeightedGrid grid) {
        for (int y = 0; y < grid.height(); y++) {
            for (int x = 0; x < grid.width(); x++) {
                grid.block(x, y);
            }
        }
    }
}
