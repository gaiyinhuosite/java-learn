package io.github.gaiyinhuosite.raft;

import java.util.List;

/** Raft RPCs. Responses carry the sender's current term so the peer can step down. */
public sealed interface Rpc
        permits Rpc.RequestVote, Rpc.RequestVoteResponse, Rpc.AppendEntries, Rpc.AppendEntriesResponse {

    /** Ask for a vote in {@code term}. The log arguments are the election-restriction check. */
    record RequestVote(long term, int candidateId, int lastLogIndex, long lastLogTerm) implements Rpc {
        public RequestVote {
            if (term < 0 || candidateId < 0 || lastLogIndex < 0 || lastLogTerm < 0) {
                throw new IllegalArgumentException("request vote");
            }
        }
    }

    /** {@code voteGranted} is meaningful only when {@code term} equals the candidate's term. */
    record RequestVoteResponse(long term, boolean voteGranted) implements Rpc {
        public RequestVoteResponse {
            if (term < 0) {
                throw new IllegalArgumentException("term");
            }
        }
    }

    /**
     * Heartbeat and log replication. {@code prevLogIndex}/{@code prevLogTerm} are the consistency
     * check; {@code leaderCommit} lets the follower advance its commit index.
     */
    record AppendEntries(
            long term,
            int leaderId,
            int prevLogIndex,
            long prevLogTerm,
            List<LogEntry> entries,
            int leaderCommit) implements Rpc {
        public AppendEntries {
            if (term < 0 || leaderId < 0 || prevLogIndex < 0 || prevLogTerm < 0 || leaderCommit < 0) {
                throw new IllegalArgumentException("append entries");
            }
            if (entries == null) {
                throw new IllegalArgumentException("entries");
            }
            entries = List.copyOf(entries);
        }
    }

    /**
     * {@code prevLogIndex} identifies which probe this answer belongs to, so a delayed answer cannot
     * move {@code nextIndex} backwards. On failure, {@code hint} is the next index the leader should
     * try: the follower's length when the log is short, otherwise the first index of the conflicting
     * term.
     */
    record AppendEntriesResponse(
            long term,
            boolean success,
            int prevLogIndex,
            int entryCount,
            int hint) implements Rpc {
        public AppendEntriesResponse {
            if (term < 0 || prevLogIndex < 0 || entryCount < 0 || hint < 0) {
                throw new IllegalArgumentException("append entries response");
            }
        }
    }
}
