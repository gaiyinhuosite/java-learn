package io.github.gaiyinhuosite.raft;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Random;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Wires {@link RaftNode}s to a {@link SimulatedNetwork} and steps them on a {@link LogicalClock}.
 * Each tick delivers due messages first, then runs timers in node-id order, then delivers anything
 * a timer just sent with delay 0 before the next node looks at its timer.
 */
public final class RaftCluster {

    private final LogicalClock clock = new LogicalClock();
    private final SimulatedNetwork network;
    private final RaftNode[] nodes;
    private final Map<Long, Integer> leadersByTerm = new LinkedHashMap<>();
    private final Set<String> violations = new LinkedHashSet<>();

    private RaftCluster(SimConfig config) {
        network = new SimulatedNetwork(config);
        nodes = new RaftNode[config.nodes()];
        for (int id = 0; id < nodes.length; id++) {
            Random random = new Random(config.seed() ^ (0x9E3779B97F4A7C15L * (id + 1)));
            nodes[id] = new RaftNode(id, nodes.length, random, config, network::send);
        }
    }

    public static RaftCluster create(SimConfig config) {
        if (config == null) {
            throw new IllegalArgumentException("config");
        }
        return new RaftCluster(config);
    }

    public int now() {
        return clock.now();
    }

    public int size() {
        return nodes.length;
    }

    public RaftNode node(int id) {
        if (id < 0 || id >= nodes.length) {
            throw new IllegalArgumentException("node " + id);
        }
        return nodes[id];
    }

    public SimulatedNetwork network() {
        return network;
    }

    /** Highest-term running leader, or empty. Two leaders in one term are recorded as a violation. */
    public OptionalInt leader() {
        int chosen = -1;
        long term = Long.MIN_VALUE;
        for (RaftNode node : nodes) {
            if (!node.isRunning() || node.role() != Role.LEADER) {
                continue;
            }
            if (chosen < 0 || node.currentTerm() > term) {
                chosen = node.id();
                term = node.currentTerm();
            }
        }
        return chosen < 0 ? OptionalInt.empty() : OptionalInt.of(chosen);
    }

    public List<Integer> leaders() {
        List<Integer> ids = new ArrayList<>();
        for (RaftNode node : nodes) {
            if (node.isRunning() && node.role() == Role.LEADER) {
                ids.add(node.id());
            }
        }
        return List.copyOf(ids);
    }

    /** First leader observed in each term. A term never changes leader. */
    public Map<Long, Integer> leadersByTerm() {
        return Map.copyOf(leadersByTerm);
    }

    public List<String> safetyViolations() {
        return List.copyOf(violations);
    }

    public void tick() {
        int now = clock.tick();
        drain(now);
        for (RaftNode node : nodes) {
            if (node.isRunning()) {
                node.onTick(now);
            }
            drain(now);
        }
        noteSafety();
    }

    public void tick(int times) {
        if (times < 0) {
            throw new IllegalArgumentException("times");
        }
        for (int i = 0; i < times; i++) {
            tick();
        }
    }

    /** Step until {@code condition} holds or {@code maxTicks} elapse. The check runs before each step. */
    public boolean tickUntil(Predicate<RaftCluster> condition, int maxTicks) {
        if (condition == null) {
            throw new IllegalArgumentException("condition");
        }
        if (maxTicks < 0) {
            throw new IllegalArgumentException("maxTicks");
        }
        if (condition.test(this)) {
            return true;
        }
        for (int i = 0; i < maxTicks; i++) {
            tick();
            if (condition.test(this)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Propose {@code command} through {@code nodeId}. Returns the log index, or {@code -1} if that
     * node is not a running leader.
     */
    public int propose(int nodeId, Command command) {
        return node(nodeId).propose(command, clock.now());
    }

    /** Start an election on a running node immediately. */
    public void campaign(int nodeId) {
        node(nodeId).campaign(clock.now());
    }

    public void crash(int nodeId) {
        node(nodeId).crash();
        network.setDown(nodeId, true);
    }

    public void restart(int nodeId) {
        network.setDown(nodeId, false);
        node(nodeId).restart(clock.now());
    }

    public void isolate(int nodeId) {
        network.isolate(nodeId);
    }

    public void partition(Set<Integer> side) {
        network.partition(side);
    }

    public void heal() {
        network.heal();
    }

    public void dropNext(int count) {
        network.dropNext(count);
    }

    /**
     * Every running node has the same log, has committed and applied that entire log, and therefore
     * has the same map. Identical uncommitted tails do not count: a quiescent cluster has caught
     * {@code commitIndex} up to the last index.
     */
    public boolean fullyConverged() {
        if (nodes.length == 0) {
            return true;
        }
        List<LogEntry> log = null;
        int commit = -1;
        Map<String, String> kv = null;
        for (RaftNode node : nodes) {
            if (!node.isRunning()
                    || node.lastApplied() != node.commitIndex()
                    || node.commitIndex() != node.lastLogIndex()) {
                return false;
            }
            if (log == null) {
                log = node.log();
                commit = node.commitIndex();
                kv = node.stateMachine().snapshot();
                continue;
            }
            if (node.commitIndex() != commit || !node.log().equals(log) || !node.stateMachine().snapshot().equals(kv)) {
                return false;
            }
        }
        return true;
    }

    public String describe() {
        StringBuilder text = new StringBuilder();
        text.append("t=").append(clock.now());
        text.append(" leaders=").append(leaders());
        text.append(" inflight=").append(network.inflight());
        text.append('\n');
        for (RaftNode node : nodes) {
            text.append("  ").append(node.summary()).append('\n');
        }
        if (!violations.isEmpty()) {
            text.append("violations=").append(violations).append('\n');
        }
        return text.toString();
    }

    private void drain(int now) {
        int steps = 0;
        while (true) {
            List<SimulatedNetwork.Delivery> batch = network.poll(now);
            if (batch.isEmpty()) {
                return;
            }
            steps++;
            if (steps > 100_000) {
                throw new IllegalStateException("delivery did not settle at t=" + now);
            }
            for (SimulatedNetwork.Delivery delivery : batch) {
                nodes[delivery.to()].handle(delivery.from(), delivery.rpc(), now);
            }
        }
    }

    private void noteSafety() {
        Map<Long, Integer> thisTick = new LinkedHashMap<>();
        int maxCommit = 0;
        for (RaftNode node : nodes) {
            if (!node.isRunning()) {
                continue;
            }
            if (node.commitIndex() > node.lastLogIndex()) {
                violations.add("t=" + clock.now() + " n" + node.id() + " commit past log");
            } else if (node.commitIndex() > maxCommit) {
                maxCommit = node.commitIndex();
            }
            if (node.role() != Role.LEADER) {
                continue;
            }
            Integer sameTick = thisTick.putIfAbsent(node.currentTerm(), node.id());
            if (sameTick != null && sameTick.intValue() != node.id()) {
                violations.add("t=" + clock.now() + " two leaders in term " + node.currentTerm()
                        + ": n" + sameTick + " and n" + node.id());
            }
            Integer historical = leadersByTerm.putIfAbsent(node.currentTerm(), node.id());
            if (historical != null && historical.intValue() != node.id()) {
                violations.add("term " + node.currentTerm() + " leader changed from n" + historical + " to n" + node.id());
            }
        }
        LogEntry[] committed = new LogEntry[maxCommit + 1];
        int[] owner = new int[maxCommit + 1];
        for (RaftNode node : nodes) {
            if (!node.isRunning()) {
                continue;
            }
            int limit = Math.min(node.commitIndex(), node.lastLogIndex());
            for (int index = 1; index <= limit; index++) {
                LogEntry entry = node.entryAt(index);
                if (committed[index] == null) {
                    committed[index] = entry;
                    owner[index] = node.id();
                } else if (!committed[index].equals(entry)) {
                    violations.add("t=" + clock.now() + " committed index " + index
                            + " differs between n" + owner[index] + " and n" + node.id());
                }
            }
        }
    }
}
