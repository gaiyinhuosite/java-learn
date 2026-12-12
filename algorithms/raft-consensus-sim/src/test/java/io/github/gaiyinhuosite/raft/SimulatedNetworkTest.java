package io.github.gaiyinhuosite.raft;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class SimulatedNetworkTest {

    @Test
    void delayHoldsMessagesUntilTheLogicalTick() {
        SimulatedNetwork network = new SimulatedNetwork(new SimConfig(2, 1L, 2, 20, 0, 3, 5, 0.0));
        network.send(0, 1, vote(1), 0);

        assertTrue(network.poll(2).isEmpty());
        assertEquals(1, network.inflight());
        List<SimulatedNetwork.Delivery> due = network.poll(5);
        assertEquals(1, due.size());
        assertEquals(0, due.get(0).from());
        assertEquals(1, due.get(0).to());
        assertEquals(0, network.inflight());
        assertTrue(network.poll(5).isEmpty());
    }

    @Test
    void sameSeedReplaysDropsAndDelays() {
        assertEquals(trace(8L), trace(8L));
    }

    @Test
    void partitionAndIsolationDropUntilHeal() {
        SimulatedNetwork network = new SimulatedNetwork(SimConfig.stable(4, 1L));
        network.partition(Set.of(0, 1));
        network.send(0, 1, vote(1), 0);
        network.send(0, 2, vote(1), 0);
        assertEquals(1, network.poll(1).size());
        assertEquals(0, network.inflight());

        network.isolate(0);
        network.send(0, 1, vote(2), 1);
        assertTrue(network.poll(2).isEmpty());

        network.heal();
        network.send(0, 2, vote(3), 2);
        assertEquals(1, network.poll(3).size());
    }

    @Test
    void crashedNodeAndScriptedLossDiscardSends() {
        SimulatedNetwork network = new SimulatedNetwork(SimConfig.stable(3, 1L));
        network.setDown(1, true);
        network.send(0, 1, vote(1), 0);
        network.setDown(1, false);
        network.dropNext(1);
        network.send(0, 1, vote(2), 0);
        network.send(0, 1, vote(3), 0);
        List<SimulatedNetwork.Delivery> due = network.poll(1);
        assertEquals(1, due.size());
        assertEquals(3L, ((Rpc.RequestVote) due.get(0).rpc()).term());
    }

    @Test
    void rejectsBadControls() {
        SimulatedNetwork network = new SimulatedNetwork(SimConfig.stable(2, 1L));
        assertThrows(IllegalArgumentException.class, () -> network.partition(Set.of()));
        assertThrows(IllegalArgumentException.class, () -> network.partition(Set.of(0, 1)));
        assertThrows(IllegalArgumentException.class, () -> network.send(0, 0, vote(1), 0));
        assertThrows(IllegalArgumentException.class, () -> network.dropNext(-1));
        assertThrows(IllegalArgumentException.class, () -> network.setDropProbability(1.5));
        assertThrows(IllegalArgumentException.class, () -> new SimConfig(5, 1L, 2, 3, 0, 1, 1, 0.0));
    }

    private static String trace(long seed) {
        SimulatedNetwork network = new SimulatedNetwork(new SimConfig(3, seed, 2, 12, 0, 0, 2, 0.4));
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < 20; i++) {
            network.send(i % 3, (i + 1) % 3, vote(i + 1L), i);
        }
        for (SimulatedNetwork.Delivery delivery : network.poll(30)) {
            Rpc.RequestVote vote = (Rpc.RequestVote) delivery.rpc();
            text.append(delivery.from()).append("->").append(delivery.to()).append('@').append(vote.term()).append(';');
        }
        return text.toString();
    }

    private static Rpc.RequestVote vote(long term) {
        return new Rpc.RequestVote(term, 0, 0, 0);
    }
}
