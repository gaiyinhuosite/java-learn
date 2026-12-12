package io.github.gaiyinhuosite.raft;

/**
 * Deterministic cluster parameters. Election timeouts are staggered by node id farther apart than
 * one election round trip, with a seeded jitter inside that lane, so the same seed replays the
 * same schedule and a healthy lower id can finish an election before the next node starts one.
 */
public record SimConfig(
        int nodes,
        long seed,
        int heartbeatTicks,
        int electionTimeoutMin,
        int electionJitter,
        int minDelay,
        int maxDelay,
        double dropProbability) {

    public SimConfig {
        if (nodes < 1) {
            throw new IllegalArgumentException("nodes");
        }
        if (heartbeatTicks < 1) {
            throw new IllegalArgumentException("heartbeatTicks");
        }
        if (electionTimeoutMin < 1) {
            throw new IllegalArgumentException("electionTimeoutMin");
        }
        if (electionJitter < 0) {
            throw new IllegalArgumentException("electionJitter");
        }
        if (minDelay < 0 || maxDelay < minDelay) {
            throw new IllegalArgumentException("delay");
        }
        if (Double.isNaN(dropProbability) || dropProbability < 0.0 || dropProbability > 1.0) {
            throw new IllegalArgumentException("dropProbability");
        }
        if (electionTimeoutMin <= 3L * maxDelay) {
            throw new IllegalArgumentException("electionTimeoutMin must outlast an election round trip");
        }
        if (electionTimeoutMin <= heartbeatTicks + (maxDelay - minDelay)) {
            throw new IllegalArgumentException("electionTimeoutMin must exceed the heartbeat gap");
        }
    }

    /** Five nodes, one-tick delay, no loss. Timeouts still draw jitter from {@code seed}. */
    public static SimConfig stable(int nodes, long seed) {
        return new SimConfig(nodes, seed, 2, 12, 3, 1, 1, 0.0);
    }

    /** Largest extra ticks a node may add to its base election timeout. */
    public int maxElectionJitter() {
        return electionJitter == 0 ? 0 : electionJitter - 1;
    }

    /**
     * Gap between neighbouring node lanes. Wide enough that the latest timeout in lane {@code i}
     * plus one election (request, vote, heartbeat) lands before the earliest timeout in lane
     * {@code i + 1}.
     */
    public int electionSeparation() {
        return Math.max(1, electionJitter + 3 * maxDelay);
    }

    /**
     * Added to the election timer after a failed campaign, and again after each further failure.
     * Larger than every fresh timer, so a disrupted candidate waits while another node tries.
     */
    public int failedElectionBackoff() {
        int maxNormal = electionTimeoutMin + (nodes - 1) * electionSeparation() + maxElectionJitter();
        return maxNormal + 1;
    }
}
