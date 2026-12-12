package io.github.gaiyinhuosite.raft;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.OptionalInt;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

class RaftClusterTest {

    @Test
    void electsOneLeaderAndKeepsIt() {
        RaftCluster cluster = RaftCluster.create(SimConfig.stable(5, 1L));
        assertEquals(0, cluster.now());
        assertTrue(cluster.leaders().isEmpty());
        int leader = elect(cluster);
        assertEquals(Role.LEADER, cluster.node(leader).role());
        assertTrue(cluster.node(leader).currentTerm() >= 1);
        assertEquals(leader, cluster.node(leader).votedFor());
        long term = cluster.node(leader).currentTerm();
        cluster.tick(80);
        assertEquals(List.of(leader), cluster.leaders());
        assertEquals(term, cluster.node(leader).currentTerm());
        assertEquals(1, cluster.leadersByTerm().size());
        assertTrue(cluster.safetyViolations().isEmpty(), cluster::describe);
    }

    @Test
    void everySeedElectsASingleLeader() {
        for (long seed = 1; seed <= 25; seed++) {
            long current = seed;
            RaftCluster cluster = RaftCluster.create(SimConfig.stable(5, current));
            assertTrue(cluster.tickUntil(c -> c.leaders().size() == 1, 400),
                    () -> "seed " + current + "\n" + cluster.describe());
            assertEquals(1, cluster.leaders().size());
            assertTrue(cluster.safetyViolations().isEmpty(), cluster::describe);
        }
    }

    @Test
    void replicatesPutsAndDeletesThenCommitsOnEveryNode() {
        RaftCluster cluster = RaftCluster.create(SimConfig.stable(5, 2L));
        int leader = elect(cluster);
        assertEquals(-1, cluster.propose(other(leader), new Command.Put("nope", "1")));
        cluster.propose(leader, new Command.Put("alpha", "1"));
        cluster.propose(leader, new Command.Put("beta", "2"));
        cluster.propose(leader, new Command.Put("alpha", "9"));
        cluster.propose(leader, new Command.Delete("beta"));
        assertTrue(cluster.tickUntil(RaftCluster::fullyConverged, 400), cluster::describe);

        for (int id = 0; id < cluster.size(); id++) {
            RaftNode node = cluster.node(id);
            assertEquals("9", node.stateMachine().get("alpha"));
            assertNull(node.stateMachine().get("beta"));
            assertTrue(node.commitIndex() >= 5);
            assertEquals(node.commitIndex(), node.lastApplied());
            assertEquals(cluster.node(0).log(), node.log());
        }
        assertTrue(cluster.safetyViolations().isEmpty(), cluster::describe);
    }

    @Test
    void oneLeaderPerTermAcrossCrashes() {
        RaftCluster cluster = RaftCluster.create(SimConfig.stable(5, 3L));
        long previous = 0;
        for (int round = 0; round < 3; round++) {
            final long floor = previous;
            assertTrue(cluster.tickUntil(c -> {
                OptionalInt current = c.leader();
                return current.isPresent() && c.node(current.getAsInt()).currentTerm() > floor;
            }, 500), cluster::describe);
            int leader = cluster.leader().orElseThrow();
            previous = cluster.node(leader).currentTerm();
            cluster.propose(leader, new Command.Put("round", Integer.toString(round)));
            cluster.tick(30);
            assertEquals(List.of(Integer.valueOf(leader)), cluster.leaders(), cluster.describe());
            cluster.crash(leader);
        }
        assertTrue(cluster.leadersByTerm().size() >= 3);
        assertTrue(cluster.safetyViolations().isEmpty(), cluster::describe);
    }

    @Test
    void crashedLeaderIsReplacedAndRestartReplaysCommittedState() {
        RaftCluster cluster = RaftCluster.create(SimConfig.stable(5, 4L));
        int leader = elect(cluster);
        cluster.propose(leader, new Command.Put("alpha", "1"));
        cluster.propose(leader, new Command.Put("beta", "2"));
        assertTrue(cluster.tickUntil(RaftCluster::fullyConverged, 400), cluster::describe);
        List<LogEntry> persisted = cluster.node(leader).log();
        long term = cluster.node(leader).currentTerm();
        int vote = cluster.node(leader).votedFor();

        cluster.crash(leader);
        assertFalse(cluster.node(leader).isRunning());
        assertEquals(persisted, cluster.node(leader).log());
        final int crashed = leader;
        assertTrue(cluster.tickUntil(c -> {
            OptionalInt current = c.leader();
            return current.isPresent() && current.getAsInt() != crashed;
        }, 500), cluster::describe);
        int replacement = cluster.leader().orElseThrow();
        assertTrue(cluster.node(replacement).currentTerm() > term);
        int gamma = cluster.propose(replacement, new Command.Put("gamma", "3"));
        assertTrue(gamma > 0);
        assertTrue(cluster.tickUntil(c -> runningCommitted(c, "gamma", "3") >= 3, 400), cluster::describe);

        cluster.restart(leader);
        assertEquals(Role.FOLLOWER, cluster.node(leader).role());
        assertEquals(term, cluster.node(leader).currentTerm());
        assertEquals(vote, cluster.node(leader).votedFor());
        assertEquals(persisted, cluster.node(leader).log());
        assertNull(cluster.node(leader).stateMachine().get("alpha"));

        assertTrue(cluster.tickUntil(RaftCluster::fullyConverged, 800), cluster::describe);
        assertEquals(Role.FOLLOWER, cluster.node(leader).role());
        for (int id = 0; id < cluster.size(); id++) {
            assertEquals("1", cluster.node(id).stateMachine().get("alpha"));
            assertEquals("2", cluster.node(id).stateMachine().get("beta"));
            assertEquals("3", cluster.node(id).stateMachine().get("gamma"));
        }
        assertTrue(cluster.safetyViolations().isEmpty(), cluster::describe);
    }

    @Test
    void minorityCannotCommitAndLogsMatchAfterHeal() {
        RaftCluster cluster = RaftCluster.create(SimConfig.stable(5, 5L));
        int leader = elect(cluster);
        cluster.propose(leader, new Command.Put("alpha", "1"));
        assertTrue(cluster.tickUntil(RaftCluster::fullyConverged, 400), cluster::describe);
        int commitBefore = cluster.node(leader).commitIndex();
        long termBefore = cluster.node(leader).currentTerm();

        int partner = (leader + 1) % cluster.size();
        cluster.partition(Set.of(Integer.valueOf(leader), Integer.valueOf(partner)));
        int lost = cluster.propose(leader, new Command.Put("lost", "x"));
        assertTrue(lost > commitBefore);

        Set<Integer> majority = everyoneExcept(cluster.size(), leader, partner);
        assertTrue(cluster.tickUntil(c -> leaderAmong(c, majority, termBefore).isPresent(), 800), cluster::describe);
        int majorityLeader = leaderAmong(cluster, majority, termBefore).orElseThrow();
        int kept = cluster.propose(majorityLeader, new Command.Put("kept", "1"));
        assertTrue(cluster.tickUntil(c -> committedBy(c, majority, kept), 400), cluster::describe);
        assertEquals(commitBefore, cluster.node(leader).commitIndex(), cluster.describe());
        assertEquals(Role.LEADER, cluster.node(leader).role());
        assertNull(cluster.node(leader).stateMachine().get("lost"));
        assertEquals("1", cluster.node(majorityLeader).stateMachine().get("kept"));

        cluster.heal();
        assertTrue(cluster.tickUntil(RaftCluster::fullyConverged, 2_000), cluster::describe);
        assertEquals(1, cluster.leaders().size(), cluster.describe());
        for (int id = 0; id < cluster.size(); id++) {
            RaftNode node = cluster.node(id);
            assertEquals("1", node.stateMachine().get("alpha"));
            assertEquals("1", node.stateMachine().get("kept"));
            assertNull(node.stateMachine().get("lost"));
            assertFalse(committed(node, new Command.Put("lost", "x")), node.summary());
            assertEquals(cluster.node(0).log(), node.log());
        }
        assertTrue(cluster.safetyViolations().isEmpty(), cluster::describe);
    }

    @Test
    void oldLeaderStepsDownAfterPartitionHeals() {
        RaftCluster cluster = RaftCluster.create(SimConfig.stable(5, 6L));
        int leader = elect(cluster);
        cluster.propose(leader, new Command.Put("alpha", "1"));
        assertTrue(cluster.tickUntil(RaftCluster::fullyConverged, 400), cluster::describe);
        long termBefore = cluster.node(leader).currentTerm();
        int partner = (leader + 1) % cluster.size();
        cluster.partition(Set.of(Integer.valueOf(leader), Integer.valueOf(partner)));
        Set<Integer> majority = everyoneExcept(cluster.size(), leader, partner);
        assertTrue(cluster.tickUntil(c -> leaderAmong(c, majority, termBefore).isPresent(), 800), cluster::describe);
        int majorityLeader = leaderAmong(cluster, majority, termBefore).orElseThrow();
        long majorityTerm = cluster.node(majorityLeader).currentTerm();
        assertEquals(Role.LEADER, cluster.node(leader).role());
        assertTrue(majorityTerm > termBefore);

        cluster.heal();
        final int old = leader;
        assertTrue(cluster.tickUntil(
                c -> c.node(old).role() == Role.FOLLOWER && c.node(old).currentTerm() >= majorityTerm,
                200), cluster::describe);
        assertEquals(Integer.valueOf(majorityLeader), cluster.leadersByTerm().get(Long.valueOf(majorityTerm)));
        assertTrue(cluster.tickUntil(RaftCluster::fullyConverged, 2_000), cluster::describe);
        assertEquals(1, cluster.leaders().size());
        assertEquals("1", cluster.node(old).stateMachine().get("alpha"));
        assertTrue(cluster.safetyViolations().isEmpty(), cluster::describe);
    }

    @Test
    void staleCandidateIsDeniedAndCommittedPrefixIsRepaired() {
        RaftCluster cluster = RaftCluster.create(SimConfig.stable(3, 7L));
        int leader = elect(cluster);
        cluster.propose(leader, new Command.Put("alpha", "1"));
        assertTrue(cluster.tickUntil(RaftCluster::fullyConverged, 400), cluster::describe);
        int behind = (leader + 1) % cluster.size();
        int peer = (leader + 2) % cluster.size();
        int commit = cluster.node(leader).commitIndex();
        cluster.isolate(behind);
        int extra = cluster.propose(leader, new Command.Put("beta", "2"));
        assertTrue(cluster.tickUntil(c -> c.node(leader).commitIndex() >= extra
                && c.node(peer).commitIndex() >= extra, 300), cluster::describe);
        assertTrue(cluster.node(behind).commitIndex() < extra);

        cluster.heal();
        cluster.campaign(behind);
        cluster.tick(4);
        assertNotEquals(Role.LEADER, cluster.node(behind).role(), cluster.describe());
        assertNotEquals(behind, cluster.node(leader).votedFor());
        assertTrue(cluster.node(leader).commitIndex() >= commit);
        assertTrue(cluster.tickUntil(RaftCluster::fullyConverged, 800), cluster::describe);
        for (int id = 0; id < 3; id++) {
            assertEquals("1", cluster.node(id).stateMachine().get("alpha"));
            assertEquals("2", cluster.node(id).stateMachine().get("beta"));
        }
        assertTrue(cluster.safetyViolations().isEmpty(), cluster::describe);
    }

    @Test
    void scriptedLossAndRandomDelayStillCommit() {
        RaftCluster dropped = RaftCluster.create(SimConfig.stable(5, 8L));
        dropped.dropNext(8);
        elect(dropped);
        assertTrue(dropped.tickUntil(RaftCluster::fullyConverged, 800), dropped::describe);
        int leader = dropped.leader().orElseThrow();
        dropped.dropNext(4);
        int index = dropped.propose(leader, new Command.Put("alpha", "1"));
        assertTrue(index > 0, dropped::describe);
        assertTrue(dropped.tickUntil(RaftCluster::fullyConverged, 800), dropped::describe);
        assertEquals("1", dropped.node(0).stateMachine().get("alpha"), dropped::describe);
        assertTrue(dropped.safetyViolations().isEmpty(), dropped::describe);

        SimConfig lossy = new SimConfig(5, 9L, 2, 16, 3, 0, 2, 0.2);
        RaftCluster delayed = RaftCluster.create(lossy);
        assertTrue(delayed.tickUntil(c -> c.leaders().size() == 1, 4_000), delayed::describe);
        int elected = delayed.leader().orElseThrow();
        delayed.propose(elected, new Command.Put("beta", "7"));
        delayed.propose(elected, new Command.Delete("beta"));
        delayed.propose(elected, new Command.Put("beta", "8"));
        assertTrue(delayed.tickUntil(RaftCluster::fullyConverged, 8_000), delayed::describe);
        for (int id = 0; id < delayed.size(); id++) {
            assertEquals("8", delayed.node(id).stateMachine().get("beta"));
        }
        assertTrue(delayed.safetyViolations().isEmpty(), delayed::describe);
    }

    @Test
    void sameSeedReplaysTheCluster() {
        assertEquals(script(4L), script(4L));
        assertEquals(script(12L), script(12L));
    }

    @Test
    void singleNodeCommitsLocallyAndRestartKeepsTheLog() {
        RaftCluster cluster = RaftCluster.create(SimConfig.stable(1, 1L));
        assertTrue(cluster.tickUntil(c -> c.leaders().size() == 1, 80), cluster::describe);
        int index = cluster.propose(0, new Command.Put("alpha", "b"));
        assertTrue(index > 0);
        assertEquals(index, cluster.node(0).commitIndex());
        assertEquals("b", cluster.node(0).stateMachine().get("alpha"));
        List<LogEntry> log = cluster.node(0).log();
        cluster.crash(0);
        cluster.restart(0);
        assertEquals(log, cluster.node(0).log());
        assertEquals(0, cluster.node(0).commitIndex());
        assertNull(cluster.node(0).stateMachine().get("alpha"));
        assertTrue(cluster.tickUntil(RaftCluster::fullyConverged, 200), cluster::describe);
        assertEquals("b", cluster.node(0).stateMachine().get("alpha"));
    }

    @Test
    void churnPreservesCommittedPrefix() {
        RaftCluster cluster = RaftCluster.create(SimConfig.stable(5, 11L));
        assertTrue(cluster.tickUntil(c -> c.leaders().size() == 1, 400), cluster::describe);
        List<LogEntry> prefix = new ArrayList<>();
        Random script = new Random(11L);
        for (int step = 0; step < 40; step++) {
            int action = script.nextInt(5);
            if (action == 0) {
                OptionalInt leader = cluster.leader();
                if (leader.isPresent()) {
                    cluster.propose(leader.getAsInt(), new Command.Put("k" + step, "v" + script.nextInt(10)));
                }
            } else if (action == 1 && running(cluster) > 3) {
                int id = script.nextInt(cluster.size());
                if (cluster.node(id).isRunning()) {
                    cluster.crash(id);
                }
            } else if (action == 2) {
                int id = script.nextInt(cluster.size());
                if (!cluster.node(id).isRunning()) {
                    cluster.restart(id);
                }
            } else if (action == 3) {
                int a = script.nextInt(cluster.size());
                int b = (a + 1 + script.nextInt(cluster.size() - 1)) % cluster.size();
                cluster.partition(Set.of(Integer.valueOf(a), Integer.valueOf(b)));
            } else {
                cluster.heal();
            }
            rememberCommitted(cluster, prefix);
            cluster.tick(script.nextInt(15) + 1);
            rememberCommitted(cluster, prefix);
            assertTrue(cluster.safetyViolations().isEmpty(), cluster::describe);
        }
        cluster.heal();
        for (int id = 0; id < cluster.size(); id++) {
            if (!cluster.node(id).isRunning()) {
                cluster.restart(id);
            }
        }
        assertTrue(cluster.tickUntil(RaftCluster::fullyConverged, 8_000), cluster::describe);
        assertTrue(cluster.safetyViolations().isEmpty(), cluster::describe);
        List<LogEntry> finalLog = cluster.node(0).log();
        assertFalse(prefix.isEmpty(), cluster.describe());
        assertTrue(finalLog.size() >= prefix.size(), cluster.describe());
        for (int i = 0; i < prefix.size(); i++) {
            assertEquals(prefix.get(i), finalLog.get(i), "index " + (i + 1) + "\n" + cluster.describe());
        }
    }

    @Test
    void demoScenarioCompletes() {
        Main.run(SimConfig.stable(5, 42L));
        Main.run(SimConfig.stable(3, 1L));
    }

    @Test
    void rejectsBadClientInput() {
        RaftCluster cluster = RaftCluster.create(SimConfig.stable(1, 1L));
        assertTrue(cluster.tickUntil(c -> c.leaders().size() == 1, 80));
        assertThrows(IllegalArgumentException.class, () -> cluster.propose(0, new Command.NoOp()));
        assertThrows(IllegalArgumentException.class, () -> new Command.Put("", "v"));
        assertThrows(IllegalArgumentException.class, () -> new Command.Delete(null));
        assertThrows(IllegalArgumentException.class, () -> cluster.tick(-1));
        assertThrows(IllegalArgumentException.class, () -> RaftCluster.create(null));
    }

    private static int elect(RaftCluster cluster) {
        assertTrue(cluster.tickUntil(c -> c.leaders().size() == 1, 400), cluster::describe);
        return cluster.leader().orElseThrow();
    }

    private static int other(int leader) {
        return leader == 0 ? 1 : 0;
    }

    private static Set<Integer> everyoneExcept(int size, int first, int second) {
        Set<Integer> ids = new LinkedHashSet<>();
        for (int id = 0; id < size; id++) {
            if (id != first && id != second) {
                ids.add(Integer.valueOf(id));
            }
        }
        return ids;
    }

    private static int runningCommitted(RaftCluster cluster, String key, String value) {
        int count = 0;
        for (int id = 0; id < cluster.size(); id++) {
            RaftNode node = cluster.node(id);
            if (node.isRunning() && value.equals(node.stateMachine().get(key))) {
                count++;
            }
        }
        return count;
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
        return index > 0;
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

    private static int running(RaftCluster cluster) {
        int count = 0;
        for (int id = 0; id < cluster.size(); id++) {
            if (cluster.node(id).isRunning()) {
                count++;
            }
        }
        return count;
    }

    private static void rememberCommitted(RaftCluster cluster, List<LogEntry> prefix) {
        for (int id = 0; id < cluster.size(); id++) {
            RaftNode node = cluster.node(id);
            if (!node.isRunning()) {
                continue;
            }
            List<LogEntry> log = node.log();
            int commit = Math.min(node.commitIndex(), log.size());
            while (prefix.size() < commit) {
                prefix.add(log.get(prefix.size()));
            }
        }
    }

    private static String script(long seed) {
        RaftCluster cluster = RaftCluster.create(SimConfig.stable(5, seed));
        assertTrue(cluster.tickUntil(c -> c.leaders().size() == 1, 400), cluster::describe);
        int leader = cluster.leader().orElseThrow();
        cluster.propose(leader, new Command.Put("k", "v"));
        cluster.tick(40);
        return cluster.describe();
    }
}
