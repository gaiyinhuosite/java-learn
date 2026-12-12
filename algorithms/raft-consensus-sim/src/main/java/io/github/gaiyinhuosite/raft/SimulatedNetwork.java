package io.github.gaiyinhuosite.raft;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * In-memory network. Delivery time, loss, and partition cuts come from the config seed and the
 * explicit controls below, never from wall-clock delay. Messages are handed out in send order on
 * the tick they are due.
 */
public final class SimulatedNetwork {

    private final SimConfig config;
    private final Random random;
    private final int[] group;
    private final boolean[] down;
    private final List<Letter> inflight = new ArrayList<>();
    private double dropProbability;
    private int forcedDrops;

    public SimulatedNetwork(SimConfig config) {
        if (config == null) {
            throw new IllegalArgumentException("config");
        }
        this.config = config;
        this.random = new Random(config.seed());
        this.group = new int[config.nodes()];
        this.down = new boolean[config.nodes()];
        this.dropProbability = config.dropProbability();
    }

    /** One RPC that {@link #poll(int)} decided is ready. */
    public record Delivery(int from, int to, Rpc rpc) {
    }

    /**
     * Enqueue {@code rpc} from {@code from} to {@code to}, or drop it. A crashed node, a partition
     * cut, {@link #dropNext(int)}, and the configured probability all discard the message here.
     * Delay is inclusive of {@code minDelay} and {@code maxDelay}.
     */
    public void send(int from, int to, Rpc rpc, int now) {
        check(from);
        check(to);
        if (from == to) {
            throw new IllegalArgumentException("send to self");
        }
        if (rpc == null) {
            throw new IllegalArgumentException("rpc");
        }
        if (!canTalk(from, to)) {
            return;
        }
        if (forcedDrops > 0) {
            forcedDrops--;
            return;
        }
        if (dropProbability > 0.0 && random.nextDouble() < dropProbability) {
            return;
        }
        int delay = config.minDelay();
        int span = config.maxDelay() - config.minDelay();
        if (span > 0) {
            delay += random.nextInt(span + 1);
        }
        inflight.add(new Letter(from, to, now + delay, rpc));
    }

    /** Remove and return every queued message whose delivery tick is {@code now} or earlier. */
    public List<Delivery> poll(int now) {
        List<Delivery> due = new ArrayList<>();
        Iterator<Letter> it = inflight.iterator();
        while (it.hasNext()) {
            Letter letter = it.next();
            if (letter.deliverAt > now) {
                continue;
            }
            it.remove();
            if (!canTalk(letter.from, letter.to)) {
                continue;
            }
            due.add(new Delivery(letter.from, letter.to, letter.rpc));
        }
        return due;
    }

    public int inflight() {
        return inflight.size();
    }

    public int groupOf(int node) {
        check(node);
        return group[node];
    }

    public boolean isDown(int node) {
        check(node);
        return down[node];
    }

    /** Stop or resume delivery for a crashed process. Persistent Raft state is not stored here. */
    public void setDown(int node, boolean isDown) {
        check(node);
        down[node] = isDown;
    }

    /**
     * Put {@code side} in one group and everyone else in another. Messages already queued across
     * the cut are discarded when they come due.
     */
    public void partition(Set<Integer> side) {
        if (side == null || side.isEmpty() || side.size() >= group.length) {
            throw new IllegalArgumentException("partition must split the cluster");
        }
        for (int id : side) {
            check(id);
        }
        for (int i = 0; i < group.length; i++) {
            group[i] = side.contains(i) ? 1 : 0;
        }
    }

    /** Give {@code node} a private group so it cannot reach anybody. */
    public void isolate(int node) {
        check(node);
        group[node] = -1 - node;
    }

    /** Return every node to group 0. Does not restart crashed nodes and does not replay drops. */
    public void heal() {
        Arrays.fill(group, 0);
    }

    public void setDropProbability(double probability) {
        if (Double.isNaN(probability) || probability < 0.0 || probability > 1.0) {
            throw new IllegalArgumentException("dropProbability");
        }
        dropProbability = probability;
    }

    /** Discard the next {@code count} messages that would otherwise be queued. */
    public void dropNext(int count) {
        if (count < 0) {
            throw new IllegalArgumentException("count");
        }
        forcedDrops += count;
    }

    public boolean canTalk(int from, int to) {
        check(from);
        check(to);
        if (down[from] || down[to]) {
            return false;
        }
        return group[from] == group[to];
    }

    private void check(int node) {
        if (node < 0 || node >= group.length) {
            throw new IllegalArgumentException("node " + node);
        }
    }

    private record Letter(int from, int to, int deliverAt, Rpc rpc) {
    }
}
