package io.github.gaiyinhuosite.astar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

class PathfinderTest {

    @Test
    void startIsGoalWithoutSearching() {
        WeightedGraph<String> graph = node -> {
            throw new AssertionError("graph was queried");
        };
        Heuristic<String> heuristic = (from, to) -> {
            throw new AssertionError("heuristic was queried");
        };
        for (Pathfinder<String> finder : finders(heuristic)) {
            PathResult<String> result = finder.find(graph, "s", "s");
            assertTrue(result.found());
            assertEquals(List.of("s"), result.path());
            assertEquals(0.0, result.cost(), 0.0);
            assertEquals(0, result.expanded());
            assertTrue(result.elapsedNanos() >= 0);
        }
    }

    @Test
    void wallSeparatesStartFromGoal() {
        WeightedGrid grid = WeightedGrid.of(5, 3, Movement.EIGHT);
        for (int y = 0; y < grid.height(); y++) {
            grid.block(2, y);
        }
        GridPoint start = new GridPoint(0, 1);
        GridPoint goal = new GridPoint(4, 1);
        assertMissing(grid, start, goal, grid.admissibleHeuristic());
        assertMissing(grid, start, goal, Heuristics.zero());
    }

    @Test
    void directedEdgeTheWrongWayIsNotAShortcut() {
        ExplicitGraph<String> graph = new ExplicitGraph<>();
        graph.addEdge("s", "g", 5);
        graph.addEdge("g", "s", 1);
        assertEquals(List.of(new Edge<>("g", 5.0)), graph.successors("s"));
        assertEquals(List.of(new Edge<>("s", 5.0)), graph.predecessors("g"));
        assertEquals(List.of(new Edge<>("g", 1.0)), graph.predecessors("s"));

        PathResult<String> dijkstra = new DijkstraPathfinder<String>().find(graph, "s", "g");
        assertEquals(List.of("s", "g"), dijkstra.path());
        assertEquals(5.0, dijkstra.cost(), 0.0);
        assertAgree(graph, "s", "g", Heuristics.zero(), 0.0);
    }

    @Test
    void handWorkedDigraphPrefersTheCheapDetour() {
        ExplicitGraph<String> graph = new ExplicitGraph<>();
        graph.addEdge("s", "a", 2);
        graph.addEdge("s", "b", 5);
        graph.addEdge("a", "b", 1);
        graph.addEdge("a", "g", 10);
        graph.addEdge("b", "g", 2);
        graph.addEdge("a", "b", 9);

        PathResult<String> dijkstra = new DijkstraPathfinder<String>().find(graph, "s", "g");
        assertEquals(List.of("s", "a", "b", "g"), dijkstra.path());
        assertEquals(5.0, dijkstra.cost(), 0.0);
        assertAgree(graph, "s", "g", Heuristics.zero(), 0.0);
        Heuristic<String> zero = Heuristics.zero();
        for (Pathfinder<String> finder : finders(zero)) {
            assertEquals(List.of("s", "a", "b", "g"), finder.find(graph, "s", "g").path());
        }
    }

    @Test
    void fourDirDetourAvoidsExpensiveTerrain() {
        WeightedGrid grid = WeightedGrid.of(5, 3, Movement.FOUR);
        grid.setTerrain(2, 1, 20);
        GridPoint start = new GridPoint(0, 1);
        GridPoint goal = new GridPoint(4, 1);
        PathResult<GridPoint> result = new DijkstraPathfinder<GridPoint>().find(grid, start, goal);
        assertEquals(6.0, result.cost(), 0.0);
        assertFalse(result.path().contains(new GridPoint(2, 1)));
        assertAgree(grid, start, goal, Heuristics.manhattan(grid.minimumTerrain()), 0.0);
        assertAgree(grid, start, goal, Heuristics.euclidean(grid.minimumTerrain()), 1e-9);
        assertAgree(grid, start, goal, Heuristics.octile(grid.minimumTerrain()), 1e-9);
    }

    @Test
    void eightDirDiagonalAndCornerCutting() {
        WeightedGrid blocked = WeightedGrid.of(2, 2, Movement.EIGHT);
        blocked.block(1, 0);
        blocked.block(0, 1);
        assertMissing(blocked, new GridPoint(0, 0), new GridPoint(1, 1), Heuristics.octile(1));

        WeightedGrid oneSide = WeightedGrid.of(2, 2, Movement.EIGHT);
        oneSide.block(0, 1);
        PathResult<GridPoint> around = new AStarPathfinder<>(Heuristics.octile(1))
                .find(oneSide, new GridPoint(0, 0), new GridPoint(1, 1));
        assertEquals(List.of(new GridPoint(0, 0), new GridPoint(1, 0), new GridPoint(1, 1)), around.path());
        assertEquals(2.0, around.cost(), 0.0);

        WeightedGrid open = WeightedGrid.of(2, 2, Movement.EIGHT);
        PathResult<GridPoint> diagonal = new DijkstraPathfinder<GridPoint>()
                .find(open, new GridPoint(0, 0), new GridPoint(1, 1));
        assertEquals(List.of(new GridPoint(0, 0), new GridPoint(1, 1)), diagonal.path());
        assertEquals(Math.sqrt(2.0), diagonal.cost(), 0.0);
        open.setTerrain(1, 1, 2);
        open.setTerrain(1, 0, 10);
        open.setTerrain(0, 1, 10);
        PathResult<GridPoint> scaled = new DijkstraPathfinder<GridPoint>()
                .find(open, new GridPoint(0, 0), new GridPoint(1, 1));
        assertEquals(List.of(new GridPoint(0, 0), new GridPoint(1, 1)), scaled.path());
        assertEquals(2 * Math.sqrt(2.0), scaled.cost(), 0.0);
        assertAgree(open, new GridPoint(0, 0), new GridPoint(1, 1), Heuristics.octile(open.minimumTerrain()), 0.0);
        assertAgree(open, new GridPoint(0, 0), new GridPoint(1, 1), Heuristics.euclidean(1), 1e-9);

        WeightedGrid cardinal = WeightedGrid.of(2, 2, Movement.FOUR);
        PathResult<GridPoint> steps = new DijkstraPathfinder<GridPoint>()
                .find(cardinal, new GridPoint(0, 0), new GridPoint(1, 1));
        assertEquals(2.0, steps.cost(), 0.0);
        assertEquals(3, steps.path().size());
    }

    @Test
    void astarExpandsFewerNodesThanDijkstraOnAnOpenMap() {
        WeightedGrid grid = WeightedGrid.of(24, 24, Movement.FOUR);
        GridPoint start = new GridPoint(0, 0);
        GridPoint goal = new GridPoint(23, 23);
        PathResult<GridPoint> dijkstra = new DijkstraPathfinder<GridPoint>().find(grid, start, goal);
        PathResult<GridPoint> astar = new AStarPathfinder<>(Heuristics.manhattan(1)).find(grid, start, goal);
        assertEquals(dijkstra.cost(), astar.cost(), 0.0);
        assertTrue(astar.expanded() < dijkstra.expanded() / 4,
                astar.expanded() + " vs " + dijkstra.expanded());

        WeightedGrid eight = WeightedGrid.of(24, 24, Movement.EIGHT);
        PathResult<GridPoint> wide = new DijkstraPathfinder<GridPoint>().find(eight, start, goal);
        PathResult<GridPoint> guided = new AStarPathfinder<>(Heuristics.octile(1)).find(eight, start, goal);
        assertEquals(wide.cost(), guided.cost(), 1e-6);
        assertTrue(guided.expanded() < wide.expanded() / 4,
                guided.expanded() + " vs " + wide.expanded());
    }

    @Test
    void astarSkipsTheSideRoomDijkstraFloods() {
        WeightedGrid grid = WeightedGrid.of(40, 18, Movement.FOUR);
        blockAll(grid);
        for (int x = 0; x < grid.width(); x++) {
            grid.setTerrain(x, 0, 1);
        }
        for (int y = 1; y <= 16; y++) {
            for (int x = 0; x < 15; x++) {
                grid.setTerrain(x, y, 1);
            }
        }
        GridPoint start = new GridPoint(0, 0);
        GridPoint goal = new GridPoint(39, 0);
        Heuristic<GridPoint> heuristic = Heuristics.manhattan(1);
        PathResult<GridPoint> dijkstra = new DijkstraPathfinder<GridPoint>().find(grid, start, goal);
        PathResult<GridPoint> astar = new AStarPathfinder<>(heuristic).find(grid, start, goal);
        PathResult<GridPoint> both = new BidirectionalAStarPathfinder<>(heuristic).find(grid, start, goal);
        assertEquals(39.0, dijkstra.cost(), 0.0);
        assertEquals(39.0, astar.cost(), 0.0);
        assertEquals(39.0, both.cost(), 0.0);
        assertTrue(dijkstra.expanded() > 200, "dijkstra " + dijkstra.expanded());
        assertTrue(astar.expanded() < dijkstra.expanded() / 2,
                astar.expanded() + " vs " + dijkstra.expanded());
    }

    @Test
    void reverseEdgeKeepsTheCostOfEnteringTheFarCell() {
        WeightedGrid grid = WeightedGrid.of(3, 1, Movement.FOUR);
        grid.setTerrain(0, 0, 1);
        grid.setTerrain(1, 0, 9);
        grid.setTerrain(2, 0, 1);
        GridPoint start = new GridPoint(0, 0);
        GridPoint middle = new GridPoint(1, 0);
        GridPoint goal = new GridPoint(2, 0);
        assertEquals(9.0, weight(grid.predecessors(middle), start), 0.0);
        assertEquals(1.0, weight(grid.predecessors(goal), middle), 0.0);
        assertEquals(9.0, weight(grid.successors(start), middle), 0.0);
        assertEquals(1.0, weight(grid.successors(middle), goal), 0.0);
        assertAgree(grid, start, goal, Heuristics.manhattan(1), 0.0);
        for (Pathfinder<GridPoint> finder : finders(Heuristics.manhattan(1))) {
            PathResult<GridPoint> result = finder.find(grid, start, goal);
            assertEquals(List.of(start, middle, goal), result.path());
            assertEquals(10.0, result.cost(), 0.0);
        }
    }

    @Test
    void randomizedWeightedGridsMatchDijkstra() {
        Random random = new Random(20261212L);
        for (int trial = 0; trial < 40; trial++) {
            int width = 6 + random.nextInt(8);
            int height = 6 + random.nextInt(8);
            Movement movement = random.nextBoolean() ? Movement.FOUR : Movement.EIGHT;
            WeightedGrid grid = WeightedGrid.of(width, height, movement);
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    if (random.nextDouble() < 0.16) {
                        grid.block(x, y);
                    } else {
                        grid.setTerrain(x, y, 1 + random.nextInt(5));
                    }
                }
            }
            GridPoint start = new GridPoint(random.nextInt(width), random.nextInt(height));
            GridPoint goal = new GridPoint(random.nextInt(width), random.nextInt(height));
            grid.setTerrain(start.x(), start.y(), 1 + random.nextInt(3));
            grid.setTerrain(goal.x(), goal.y(), 1);
            double scale = grid.minimumTerrain();
            double delta = movement == Movement.FOUR ? 0.0 : 1e-6;
            assertAgree(grid, start, goal, Heuristics.zero(), delta, trial);
            assertAgree(grid, start, goal, Heuristics.euclidean(scale), delta, trial);
            assertAgree(grid, start, goal, Heuristics.octile(scale), delta, trial);
            if (movement == Movement.FOUR) {
                assertAgree(grid, start, goal, Heuristics.manhattan(scale), delta, trial);
            }
        }
    }

    @Test
    void randomizedDirectedGraphsMatchDijkstra() {
        Random random = new Random(20261212L);
        for (int trial = 0; trial < 40; trial++) {
            int nodes = 12 + random.nextInt(12);
            ExplicitGraph<Integer> graph = new ExplicitGraph<>();
            for (int i = 0; i < nodes; i++) {
                graph.addNode(i);
            }
            for (int i = 0; i < nodes - 1; i++) {
                graph.addEdge(i, i + 1, 1 + random.nextInt(5));
            }
            int extras = nodes * 3;
            for (int edge = 0; edge < extras; edge++) {
                int from = random.nextInt(nodes);
                int to = random.nextInt(nodes);
                if (from == to) {
                    continue;
                }
                graph.addEdge(from, to, Math.abs(from - to) + random.nextInt(6));
            }
            Heuristic<Integer> distance = (from, to) -> Math.abs(from - to);
            int goal = random.nextInt(nodes);
            assertAgree(graph, 0, goal, Heuristics.zero(), 0.0, trial);
            assertAgree(graph, 0, goal, distance, 0.0, trial);
            assertAgree(graph, goal, nodes - 1, distance, 0.0, trial);
        }
    }

    @Test
    void unreachableIsolatedNode() {
        ExplicitGraph<Integer> graph = new ExplicitGraph<>();
        graph.addEdge(0, 1, 3);
        graph.addNode(2);
        assertMissing(graph, 0, 2, Heuristics.zero());
        assertMissing(graph, 0, 2, (from, to) -> Math.abs(from - to));
    }

    @Test
    void rejectsNegativeWeightsAndBadHeuristics() {
        ExplicitGraph<String> graph = new ExplicitGraph<>();
        assertThrows(IllegalArgumentException.class, () -> graph.addEdge("a", "b", -1));
        assertThrows(IllegalArgumentException.class, () -> graph.addEdge("a", "b", Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> graph.addEdge("a", "b", Double.POSITIVE_INFINITY));
        assertThrows(IllegalArgumentException.class, () -> new Edge<>("b", -0.5));
        graph.addEdge("a", "b", 1);

        WeightedGraph<String> negative = node -> List.of(new Edge<>("b", -1));
        assertThrows(IllegalArgumentException.class,
                () -> new DijkstraPathfinder<String>().find(negative, "a", "b"));

        WeightedGrid grid = WeightedGrid.of(2, 2, Movement.FOUR);
        assertThrows(IllegalArgumentException.class, () -> grid.setTerrain(0, 0, -1));
        assertThrows(IllegalArgumentException.class, () -> grid.setTerrain(0, 0, Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> Heuristics.manhattan(-0.1));
        assertThrows(IllegalArgumentException.class, () -> Heuristics.euclidean(Double.POSITIVE_INFINITY));
        assertThrows(IllegalArgumentException.class, () -> Heuristics.octile(Double.NaN));

        Heuristic<String> negativeEstimate = (from, to) -> -1;
        assertThrows(IllegalArgumentException.class,
                () -> new AStarPathfinder<>(negativeEstimate).find(graph, "a", "b"));
        assertThrows(IllegalArgumentException.class,
                () -> new BidirectionalAStarPathfinder<>(negativeEstimate).find(graph, "a", "b"));
    }

    @Test
    void rejectsNullAndBadDimensions() {
        WeightedGrid grid = WeightedGrid.of(3, 3, Movement.FOUR);
        DijkstraPathfinder<GridPoint> dijkstra = new DijkstraPathfinder<>();
        assertThrows(NullPointerException.class, () -> dijkstra.find(null, new GridPoint(0, 0), new GridPoint(1, 1)));
        assertThrows(NullPointerException.class, () -> dijkstra.find(grid, null, new GridPoint(1, 1)));
        assertThrows(NullPointerException.class, () -> dijkstra.find(grid, new GridPoint(0, 0), null));
        assertThrows(NullPointerException.class, () -> new AStarPathfinder<GridPoint>(null));
        assertThrows(NullPointerException.class, () -> new BidirectionalAStarPathfinder<GridPoint>(null));
        assertThrows(IllegalArgumentException.class, () -> WeightedGrid.of(0, 2, Movement.FOUR));
        assertThrows(IllegalArgumentException.class, () -> WeightedGrid.of(2, -1, Movement.EIGHT));
        assertThrows(NullPointerException.class, () -> WeightedGrid.of(2, 2, null));
        assertThrows(IllegalArgumentException.class, () -> grid.block(3, 0));
        assertThrows(IllegalArgumentException.class, () -> grid.terrain(0, 3));
        grid.block(1, 1);
        assertTrue(grid.blocked(1, 1));
        assertThrows(IllegalStateException.class, () -> grid.terrain(1, 1));
        grid.setTerrain(1, 1, 4);
        assertFalse(grid.blocked(1, 1));
        assertEquals(4.0, grid.terrain(1, 1), 0.0);
        assertThrows(NullPointerException.class, () -> Heuristics.manhattan(1).estimate(null, new GridPoint(0, 0)));
        assertThrows(IllegalArgumentException.class, () -> PathfinderDemo.main(new String[] {"map"}));
        assertThrows(IllegalArgumentException.class, () -> new PathResult<>(true, List.of(), 0, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new PathResult<>(false, List.of("x"), 1, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new PathResult<>(false, List.of(), 0, -1, 0));
        assertThrows(IllegalArgumentException.class, () -> new PathResult<String>(false, List.of(), 0, 0, -1));
    }

    @Test
    void heuristicClosedForms() {
        GridPoint origin = new GridPoint(0, 0);
        assertEquals(0.0, Heuristics.zero().estimate(origin, new GridPoint(4, 4)), 0.0);
        assertEquals(10.0, Heuristics.manhattan(2).estimate(origin, new GridPoint(3, 2)), 0.0);
        assertEquals(5.0, Heuristics.euclidean(1).estimate(origin, new GridPoint(3, 4)), 0.0);
        double octile = 1.5 * (3 + 2 * Math.sqrt(2.0));
        assertEquals(octile, Heuristics.octile(1.5).estimate(origin, new GridPoint(5, 2)), 0.0);
        WeightedGrid grid = WeightedGrid.of(2, 2, Movement.FOUR);
        blockAll(grid);
        grid.setTerrain(0, 0, 5);
        grid.setTerrain(1, 0, 2);
        assertEquals(2.0, grid.minimumTerrain(), 0.0);
        assertEquals(Movement.FOUR, grid.movement());
    }

    @Test
    void inadmissibleHeuristicCanMissTheShortestPath() {
        ExplicitGraph<String> graph = new ExplicitGraph<>();
        graph.addEdge("s", "a", 1);
        graph.addEdge("a", "g", 1);
        graph.addEdge("s", "g", 3);
        Heuristic<String> overestimate = (from, to) -> "a".equals(from) ? 100 : 0;
        PathResult<String> astar = new AStarPathfinder<>(overestimate).find(graph, "s", "g");
        PathResult<String> dijkstra = new DijkstraPathfinder<String>().find(graph, "s", "g");
        assertEquals(List.of("s", "a", "g"), dijkstra.path());
        assertEquals(2.0, dijkstra.cost(), 0.0);
        assertEquals(3.0, astar.cost(), 0.0);
    }

    @Test
    void demoPrintsMapsAndComparison() {
        PrintStream original = System.out;
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        System.setOut(new PrintStream(buffer, true, StandardCharsets.UTF_8));
        try {
            PathfinderDemo.main(new String[0]);
        } finally {
            System.setOut(original);
        }
        String text = buffer.toString(StandardCharsets.UTF_8);
        assertTrue(text.contains("Dijkstra"));
        assertTrue(text.contains("A* manhattan"));
        assertTrue(text.contains("Bidirectional A*"));
        assertTrue(text.contains("expanded"));
        assertTrue(text.contains("#"));
        assertTrue(text.contains("*"));
        assertTrue(text.contains("S"));
        assertTrue(text.contains("G"));
        assertTrue(text.contains("9"));
    }

    private static <N> void assertMissing(WeightedGraph<N> graph, N start, N goal, Heuristic<N> heuristic) {
        for (Pathfinder<N> finder : finders(heuristic)) {
            PathResult<N> result = finder.find(graph, start, goal);
            assertFalse(result.found());
            assertEquals(List.of(), result.path());
            assertEquals(Double.POSITIVE_INFINITY, result.cost(), 0.0);
            assertTrue(result.expanded() >= 0);
        }
    }

    private static <N> void assertAgree(
            WeightedGraph<N> graph, N start, N goal, Heuristic<N> heuristic, double delta) {
        assertAgree(graph, start, goal, heuristic, delta, -1);
    }

    private static <N> void assertAgree(
            WeightedGraph<N> graph, N start, N goal, Heuristic<N> heuristic, double delta, int trial) {
        PathResult<N> dijkstra = new DijkstraPathfinder<N>().find(graph, start, goal);
        String where = "trial " + trial + " " + start + " -> " + goal;
        for (Pathfinder<N> finder : List.of(
                new AStarPathfinder<>(heuristic),
                new BidirectionalAStarPathfinder<>(heuristic))) {
            PathResult<N> result = finder.find(graph, start, goal);
            assertEquals(dijkstra.found(), result.found(), where);
            assertEquals(dijkstra.cost(), result.cost(), delta, where + " " + finder.getClass().getSimpleName()
                    + " " + result.path());
            assertValid(graph, start, goal, result, delta, where + " " + finder.getClass().getSimpleName());
        }
        assertValid(graph, start, goal, dijkstra, delta, where + " Dijkstra");
    }

    private static <N> void assertValid(
            WeightedGraph<N> graph, N start, N goal, PathResult<N> result, double delta, String where) {
        assertTrue(result.elapsedNanos() >= 0);
        assertTrue(result.expanded() >= 0);
        if (!result.found()) {
            assertEquals(List.of(), result.path());
            return;
        }
        List<N> path = result.path();
        assertEquals(start, path.get(0));
        assertEquals(goal, path.get(path.size() - 1));
        assertEquals(path.size(), new HashSet<>(path).size(), path.toString());
        double sum = 0;
        for (int i = 0; i < path.size() - 1; i++) {
            sum += weight(graph, path.get(i), path.get(i + 1));
        }
        assertEquals(sum, result.cost(), delta == 0.0 ? 0.0 : Math.max(delta, 1e-6), where + " " + path);
    }

    private static <N> double weight(WeightedGraph<N> graph, N from, N to) {
        return weight(graph.successors(from), to);
    }

    private static <N> double weight(List<Edge<N>> edges, N to) {
        for (Edge<N> edge : edges) {
            if (edge.to().equals(to)) {
                return edge.weight();
            }
        }
        throw new AssertionError("missing edge to " + to);
    }

    private static <N> List<Pathfinder<N>> finders(Heuristic<N> heuristic) {
        List<Pathfinder<N>> finders = new ArrayList<>();
        finders.add(new DijkstraPathfinder<>());
        finders.add(new AStarPathfinder<>(heuristic));
        finders.add(new BidirectionalAStarPathfinder<>(heuristic));
        return finders;
    }

    private static void blockAll(WeightedGrid grid) {
        for (int y = 0; y < grid.height(); y++) {
            for (int x = 0; x < grid.width(); x++) {
                grid.block(x, y);
            }
        }
    }
}
