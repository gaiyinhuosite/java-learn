package io.github.gaiyinhuosite.astar;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** Rebuilds a node list from parent links. Package-private; the search classes own the policy. */
final class PathTraces {

    private PathTraces() {
    }

    static <N> List<N> unfold(Map<N, N> parent, N start, N goal) {
        ArrayList<N> reversed = new ArrayList<>();
        N cursor = goal;
        reversed.add(cursor);
        while (!cursor.equals(start)) {
            cursor = parent.get(cursor);
            if (cursor == null || reversed.size() > parent.size() + 1) {
                throw new IllegalStateException("broken parent chain");
            }
            reversed.add(cursor);
        }
        Collections.reverse(reversed);
        return List.copyOf(reversed);
    }

    static <N> List<N> stitch(Map<N, N> forward, Map<N, N> backward, N start, N meet, N goal) {
        List<N> prefix = unfold(forward, start, meet);
        if (meet.equals(goal)) {
            return prefix;
        }
        ArrayList<N> path = new ArrayList<>(prefix);
        N cursor = backward.get(meet);
        int guard = backward.size() + 1;
        while (cursor != null && guard-- > 0) {
            path.add(cursor);
            if (cursor.equals(goal)) {
                return List.copyOf(path);
            }
            cursor = backward.get(cursor);
        }
        throw new IllegalStateException("broken backward chain");
    }
}
