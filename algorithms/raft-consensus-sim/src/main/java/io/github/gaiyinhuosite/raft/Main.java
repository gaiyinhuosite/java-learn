package io.github.gaiyinhuosite.raft;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.OptionalInt;
import java.util.Set;

/**
 * Elects a leader, replicates a few keys, splits the cluster, and shows that only the majority
 * side can commit. After the cut heals, every node converges on that committed map.
 *
 * <p>Arguments: {@code [seed] [nodes]}. Defaults are seed {@code 42} and {@code 5} nodes.
 */
public final class Main {

    private Main() {
    }

    public static void main(String[] args) {
        if (args.length > 2) {
            throw new IllegalArgumentException("usage: Main [seed] [nodes]");
        }
        long seed = args.length >= 1 ? Long.parseLong(args[0]) : 42L;
        int nodes = args.length >= 2 ? Integer.parseInt(args[1]) : 5;
        if (nodes < 3) {
            throw new IllegalArgumentException("nodes must be at least 3");
        }
        run(SimConfig.stable(nodes, seed));
    }

    /** Runs the election, replication, partition, and heal transcript for {@code config}. */
    public static void run(SimConfig config) {
        if (config.nodes() < 3) {
            throw new IllegalArgumentException("nodes must be at least 3");
        }
        RaftCluster cluster = RaftCluster.create(config);
        System.out.println("nodes=" + config.nodes()
                + " seed=" + config.seed()
                + " heartbeat=" + config.heartbeatTicks()
                + " electionMin=" + config.electionTimeoutMin()
                + " delay=" + config.minDelay() + ".." + config.maxDelay()
                + " drop=" + config.dropProbability());

        require(cluster.tickUntil(c -> c.leaders().size() == 1, 500), cluster, "election");
        int leader = cluster.leader().orElseThrow();
        System.out.println("t=" + cluster.now() + " leader=n" + leader
                + " term=" + cluster.node(leader).currentTerm());

        cluster.propose(leader, new Command.Put("alpha", "1"));
        cluster.propose(leader, new Command.Put("beta", "2"));
        cluster.propose(leader, new Command.Put("alpha", "9"));
        cluster.propose(leader, new Command.Delete("beta"));
        require(cluster.tickUntil(RaftCluster::fullyConverged, 500), cluster, "replicate");
        System.out.println("t=" + cluster.now() + " replicated");
        printNodes(cluster);

        int minoritySize = (config.nodes() - 1) / 2;
        List<Integer> minorityIds = new ArrayList<>();
        minorityIds.add(Integer.valueOf(leader));
        for (int id = 0; minorityIds.size() < minoritySize && id < config.nodes(); id++) {
            if (id != leader) {
                minorityIds.add(Integer.valueOf(id));
            }
        }
        Set<Integer> minority = new LinkedHashSet<>(minorityIds);
        Set<Integer> majority = new LinkedHashSet<>();
        for (int id = 0; id < config.nodes(); id++) {
            if (!minority.contains(Integer.valueOf(id))) {
                majority.add(Integer.valueOf(id));
            }
        }
        long termBefore = cluster.node(leader).currentTerm();
        int commitBefore = cluster.node(leader).commitIndex();
        cluster.partition(minority);
        int lostIndex = cluster.propose(leader, new Command.Put("lost", "x"));
        System.out.println("t=" + cluster.now() + " partition minority=" + minorityIds
                + " majority=" + majority + " lostIndex=" + lostIndex);

        require(cluster.tickUntil(c -> leaderAmong(c, majority, termBefore).isPresent(), 800),
                cluster, "majority election");
        int majorityLeader = leaderAmong(cluster, majority, termBefore).orElseThrow();
        System.out.println("t=" + cluster.now() + " majority leader=n" + majorityLeader
                + " term=" + cluster.node(majorityLeader).currentTerm()
                + " oldLeader=" + cluster.node(leader).role());
        int keptIndex = cluster.propose(majorityLeader, new Command.Put("kept", "1"));
        require(cluster.tickUntil(c -> committedBy(c, majority, keptIndex), 500), cluster, "majority commit");
        if (cluster.node(leader).commitIndex() >= lostIndex) {
            throw new IllegalStateException("minority committed a split-brain write\n" + cluster.describe());
        }
        if (cluster.node(leader).commitIndex() != commitBefore) {
            throw new IllegalStateException("minority commit index moved\n" + cluster.describe());
        }
        System.out.println("t=" + cluster.now() + " majority committed keptIndex=" + keptIndex
                + " minorityCommit=" + cluster.node(leader).commitIndex());
        System.out.println("  minority " + cluster.node(leader).summary());
        System.out.println("  majority " + cluster.node(majorityLeader).summary());

        cluster.heal();
        System.out.println("t=" + cluster.now() + " heal");
        require(cluster.tickUntil(RaftCluster::fullyConverged, 2_000), cluster, "heal");
        require(cluster.tickUntil(c -> c.leaders().size() == 1, 200), cluster, "single leader after heal");
        if (!cluster.safetyViolations().isEmpty()) {
            throw new IllegalStateException(cluster.safetyViolations().toString());
        }
        for (int id = 0; id < config.nodes(); id++) {
            RaftNode node = cluster.node(id);
            if (node.stateMachine().get("lost") != null || committed(node, new Command.Put("lost", "x"))) {
                throw new IllegalStateException("uncommitted write survived on n" + id);
            }
            if (!"9".equals(node.stateMachine().get("alpha")) || node.stateMachine().get("beta") != null) {
                throw new IllegalStateException("committed map changed on n" + id);
            }
            if (!"1".equals(node.stateMachine().get("kept"))) {
                throw new IllegalStateException("majority write missing on n" + id);
            }
        }
        System.out.println("t=" + cluster.now() + " converged leader=n" + cluster.leader().orElseThrow());
        printNodes(cluster);
    }

    private static OptionalInt leaderAmong(RaftCluster cluster, Set<Integer> ids, long termAbove) {
        int chosen = -1;
        long best = termAbove;
        for (Integer id : ids) {
            RaftNode node = cluster.node(id.intValue());
            if (node.isRunning() && node.role() == Role.LEADER && node.currentTerm() > best) {
                best = node.currentTerm();
                chosen = id.intValue();
            }
        }
        return chosen < 0 ? OptionalInt.empty() : OptionalInt.of(chosen);
    }

    private static boolean committedBy(RaftCluster cluster, Set<Integer> ids, int index) {
        for (Integer id : ids) {
            RaftNode node = cluster.node(id.intValue());
            if (node.commitIndex() < index || node.lastApplied() < index) {
                return false;
            }
        }
        return true;
    }

    private static boolean committed(RaftNode node, Command command) {
        List<LogEntry> log = node.log();
        int limit = Math.min(node.commitIndex(), log.size());
        for (int i = 0; i < limit; i++) {
            if (command.equals(log.get(i).command())) {
                return true;
            }
        }
        return false;
    }

    private static void printNodes(RaftCluster cluster) {
        for (int id = 0; id < cluster.size(); id++) {
            System.out.println("  " + cluster.node(id).summary());
        }
    }

    private static void require(boolean ok, RaftCluster cluster, String step) {
        if (!ok) {
            throw new IllegalStateException(step + " did not finish\n" + cluster.describe());
        }
    }
}
