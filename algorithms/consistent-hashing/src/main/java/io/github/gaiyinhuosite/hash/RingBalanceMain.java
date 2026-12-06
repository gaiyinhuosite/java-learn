package io.github.gaiyinhuosite.hash;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Prints how a sample of keys splits across a ring. Arguments: virtualNodes keys nodes. */
public final class RingBalanceMain {

    private RingBalanceMain() {
    }

    public static void main(String[] args) {
        int virtualNodes = args.length > 0 ? Integer.parseInt(args[0]) : 100;
        int keys = args.length > 1 ? Integer.parseInt(args[1]) : 10_000;
        int nodes = args.length > 2 ? Integer.parseInt(args[2]) : 5;
        if (virtualNodes <= 0 || keys <= 0 || nodes <= 0) {
            throw new IllegalArgumentException("virtualNodes, keys, and nodes must be positive");
        }
        ConsistentHashRing<String> ring = new ConsistentHashRing<>(virtualNodes);
        for (int i = 0; i < nodes; i++) {
            ring.addNode("node-" + i);
        }
        List<String> sample = new ArrayList<>(keys);
        for (int i = 0; i < keys; i++) {
            sample.add("k" + i);
        }
        System.out.println("virtualNodes=" + virtualNodes + " keys=" + keys + " nodes=" + nodes);
        for (Map.Entry<String, Integer> entry : ring.countKeys(sample).entrySet()) {
            System.out.println(entry.getKey() + " " + entry.getValue());
        }
    }
}
