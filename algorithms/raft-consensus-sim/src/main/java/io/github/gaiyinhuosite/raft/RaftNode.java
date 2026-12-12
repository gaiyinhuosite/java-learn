package io.github.gaiyinhuosite.raft;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * One Raft server. The cluster calls {@link #onTick(int)} and {@link #handle(int, Rpc, int)}; the
 * node answers by sending RPCs through {@link Outbound}. Persistent fields live in
 * {@link PersistentState}. Role, commit index, and the leader's match indexes are volatile.
 */
public final class RaftNode {

    /** Cap on consecutive lost elections so a backed-off timer stays inside the clock range. */
    private static final int MAX_FAILED_ELECTIONS = 8;

    private final int id;
    private final int nodeCount;
    private final Random random;
    private final Outbound outbound;
    private final int heartbeatTicks;
    private final int electionTimeoutMin;
    private final int electionJitter;
    private final int separation;
    private final int backoffStep;
    private final PersistentState persistent = new PersistentState();
    private final KvStateMachine kv = new KvStateMachine();
    private final Set<Integer> votes = new HashSet<>();

    private Role role = Role.FOLLOWER;
    private boolean running = true;
    private int commitIndex;
    private int lastApplied;
    private int electionDeadline;
    private int heartbeatDue;
    private int consecutiveFailedElections;
    private int knownLeader = -1;
    private int[] nextIndex;
    private int[] matchIndex;

    RaftNode(int id, int nodeCount, Random random, SimConfig config, Outbound outbound) {
        if (id < 0 || id >= nodeCount) {
            throw new IllegalArgumentException("id");
        }
        if (random == null || config == null || outbound == null) {
            throw new IllegalArgumentException("dependency");
        }
        this.id = id;
        this.nodeCount = nodeCount;
        this.random = random;
        this.outbound = outbound;
        this.heartbeatTicks = config.heartbeatTicks();
        this.electionTimeoutMin = config.electionTimeoutMin();
        this.electionJitter = config.electionJitter();
        this.separation = config.electionSeparation();
        this.backoffStep = config.failedElectionBackoff();
        armElectionTimer(0);
    }

    /** Sends one RPC. The network stamps the delay from {@code now}. */
    @FunctionalInterface
    interface Outbound {
        void send(int from, int to, Rpc rpc, int now);
    }

    public int id() {
        return id;
    }

    public Role role() {
        return role;
    }

    public boolean isRunning() {
        return running;
    }

    public long currentTerm() {
        return persistent.currentTerm();
    }

    /** {@link PersistentState#NONE} when this server has not voted in the current term. */
    public int votedFor() {
        return persistent.votedFor();
    }

    public int commitIndex() {
        return commitIndex;
    }

    public int lastApplied() {
        return lastApplied;
    }

    public int lastLogIndex() {
        return persistent.lastIndex();
    }

    public long lastLogTerm() {
        return persistent.lastTerm();
    }

    /** Known leader, or {@code -1}. A leader reports itself. */
    public int leaderId() {
        return role == Role.LEADER ? id : knownLeader;
    }

    public LogEntry entryAt(int index) {
        return persistent.entryAt(index);
    }

    /** Log without the index-0 sentinel. */
    public List<LogEntry> log() {
        return persistent.entries();
    }

    public KvStateMachine stateMachine() {
        return kv;
    }

    public String summary() {
        StringBuilder text = new StringBuilder();
        text.append('n').append(id).append(' ');
        text.append(running ? role : "DOWN");
        text.append(" term=").append(persistent.currentTerm());
        text.append(" vote=").append(persistent.votedFor());
        text.append(" leader=").append(leaderId());
        text.append(" commit=").append(commitIndex);
        text.append(" applied=").append(lastApplied);
        text.append(" log=").append(logText());
        text.append(" kv=").append(kv.snapshot());
        return text.toString();
    }

    /** One logical tick. Leaders heartbeat; everyone else may start an election. */
    void onTick(int now) {
        if (!running) {
            return;
        }
        if (role == Role.LEADER) {
            if (now >= heartbeatDue) {
                replicateAll(now);
                heartbeatDue = now + heartbeatTicks;
            }
            return;
        }
        if (now >= electionDeadline) {
            if (role == Role.CANDIDATE && consecutiveFailedElections < MAX_FAILED_ELECTIONS) {
                consecutiveFailedElections++;
            } else if (role != Role.CANDIDATE) {
                consecutiveFailedElections = 0;
            }
            startElection(now);
        }
    }

    /** Same transition as an election timeout, without waiting for the timer. */
    void campaign(int now) {
        if (!running) {
            throw new IllegalStateException("node " + id + " is down");
        }
        consecutiveFailedElections = 0;
        startElection(now);
    }

    /**
     * Append {@code command} on the leader and replicate it. Returns the log index, or {@code -1}
     * when this node is not a running leader. The entry is not committed yet.
     */
    int propose(Command command, int now) {
        if (!running || role != Role.LEADER) {
            return -1;
        }
        if (command == null || command instanceof Command.NoOp) {
            throw new IllegalArgumentException("command");
        }
        persistent.append(new LogEntry(persistent.currentTerm(), command));
        matchIndex[id] = persistent.lastIndex();
        advanceCommit();
        replicateAll(now);
        return persistent.lastIndex();
    }

    void handle(int from, Rpc rpc, int now) {
        if (!running) {
            return;
        }
        if (from < 0 || from >= nodeCount || from == id) {
            throw new IllegalArgumentException("from " + from);
        }
        if (rpc instanceof Rpc.RequestVote vote) {
            handleRequestVote(vote, now);
        } else if (rpc instanceof Rpc.RequestVoteResponse response) {
            handleVoteResponse(from, response, now);
        } else if (rpc instanceof Rpc.AppendEntries append) {
            handleAppendEntries(append, now);
        } else if (rpc instanceof Rpc.AppendEntriesResponse response) {
            handleAppendResponse(from, response, now);
        } else {
            throw new IllegalArgumentException("rpc");
        }
    }

    /** Stop the process. Persistent term, vote, and log stay; volatile role does not. */
    void crash() {
        running = false;
        role = Role.FOLLOWER;
        nextIndex = null;
        matchIndex = null;
        votes.clear();
        knownLeader = -1;
    }

    /** Load the persistent state as a follower and rebuild the state machine from new commits. */
    void restart(int now) {
        if (running) {
            throw new IllegalStateException("node " + id + " is running");
        }
        running = true;
        role = Role.FOLLOWER;
        commitIndex = 0;
        lastApplied = 0;
        kv.reset();
        nextIndex = null;
        matchIndex = null;
        votes.clear();
        knownLeader = -1;
        consecutiveFailedElections = 0;
        armElectionTimer(now);
    }

    private void startElection(int now) {
        role = Role.CANDIDATE;
        persistent.setCurrentTerm(persistent.currentTerm() + 1);
        persistent.setVotedFor(id);
        knownLeader = -1;
        votes.clear();
        votes.add(id);
        nextIndex = null;
        matchIndex = null;
        armElectionTimer(now);
        if (hasMajority(votes.size())) {
            becomeLeader(now);
            return;
        }
        Rpc.RequestVote vote = new Rpc.RequestVote(
                persistent.currentTerm(), id, persistent.lastIndex(), persistent.lastTerm());
        for (int peer = 0; peer < nodeCount; peer++) {
            if (peer != id) {
                outbound.send(id, peer, vote, now);
            }
        }
    }

    private void becomeLeader(int now) {
        role = Role.LEADER;
        knownLeader = id;
        consecutiveFailedElections = 0;
        persistent.append(new LogEntry(persistent.currentTerm(), new Command.NoOp()));
        nextIndex = new int[nodeCount];
        matchIndex = new int[nodeCount];
        int last = persistent.lastIndex();
        Arrays.fill(nextIndex, last);
        matchIndex[id] = last;
        advanceCommit();
        replicateAll(now);
        heartbeatDue = now + heartbeatTicks;
    }

    private void handleRequestVote(Rpc.RequestVote vote, int now) {
        boolean wasLeader = role == Role.LEADER;
        if (vote.term() > persistent.currentTerm()) {
            adoptTerm(vote.term());
            if (wasLeader) {
                consecutiveFailedElections = 0;
                armElectionTimer(now);
            }
        }
        boolean grant = vote.term() == persistent.currentTerm()
                && logUpToDate(vote.lastLogTerm(), vote.lastLogIndex())
                && (persistent.votedFor() == PersistentState.NONE || persistent.votedFor() == vote.candidateId());
        if (grant) {
            persistent.setVotedFor(vote.candidateId());
            consecutiveFailedElections = 0;
            armElectionTimer(now);
        }
        outbound.send(id, vote.candidateId(), new Rpc.RequestVoteResponse(persistent.currentTerm(), grant), now);
    }

    private void handleVoteResponse(int from, Rpc.RequestVoteResponse response, int now) {
        if (response.term() > persistent.currentTerm()) {
            adoptTerm(response.term());
            consecutiveFailedElections = 0;
            armElectionTimer(now);
            return;
        }
        if (role != Role.CANDIDATE || response.term() != persistent.currentTerm() || !response.voteGranted()) {
            return;
        }
        votes.add(from);
        if (hasMajority(votes.size())) {
            becomeLeader(now);
        }
    }

    private void handleAppendEntries(Rpc.AppendEntries append, int now) {
        if (append.term() < persistent.currentTerm()) {
            replyAppend(append.leaderId(), false, append.prevLogIndex(), append.entries().size(), 0, now);
            return;
        }
        if (append.term() > persistent.currentTerm()) {
            adoptTerm(append.term());
        }
        if (role != Role.FOLLOWER) {
            role = Role.FOLLOWER;
            nextIndex = null;
            matchIndex = null;
            votes.clear();
        }
        consecutiveFailedElections = 0;
        knownLeader = append.leaderId();
        armElectionTimer(now);
        if (!persistent.matches(append.prevLogIndex(), append.prevLogTerm())) {
            replyAppend(append.leaderId(), false, append.prevLogIndex(), append.entries().size(),
                    persistent.conflictHint(append.prevLogIndex()), now);
            return;
        }
        refuseCommittedConflict(append);
        persistent.appendResolved(append.prevLogIndex(), append.entries());
        if (append.leaderCommit() > commitIndex) {
            commitIndex = Math.min(append.leaderCommit(), persistent.lastIndex());
            applyCommitted();
        }
        int matched = append.prevLogIndex() + append.entries().size();
        replyAppend(append.leaderId(), true, append.prevLogIndex(), append.entries().size(), matched, now);
    }

    private void handleAppendResponse(int from, Rpc.AppendEntriesResponse response, int now) {
        if (response.term() > persistent.currentTerm()) {
            adoptTerm(response.term());
            consecutiveFailedElections = 0;
            armElectionTimer(now);
            return;
        }
        if (role != Role.LEADER || response.term() != persistent.currentTerm() || nextIndex == null) {
            return;
        }
        if (response.prevLogIndex() + 1 != nextIndex[from]) {
            return;
        }
        if (!response.success()) {
            int suggested = Math.max(1, response.hint());
            if (suggested >= nextIndex[from]) {
                suggested = Math.max(1, nextIndex[from] - 1);
            }
            nextIndex[from] = suggested;
            sendAppend(from, now);
            return;
        }
        int matched = response.prevLogIndex() + response.entryCount();
        if (matched > matchIndex[from]) {
            matchIndex[from] = matched;
        }
        int advanced = matchIndex[from] + 1;
        if (advanced > nextIndex[from]) {
            nextIndex[from] = advanced;
        }
        boolean committedNew = advanceCommit();
        if (nextIndex[from] <= persistent.lastIndex()) {
            sendAppend(from, now);
        } else if (committedNew) {
            replicateAll(now);
        }
    }

    private void adoptTerm(long term) {
        persistent.setCurrentTerm(term);
        persistent.setVotedFor(PersistentState.NONE);
        role = Role.FOLLOWER;
        nextIndex = null;
        matchIndex = null;
        votes.clear();
        knownLeader = -1;
    }

    private void refuseCommittedConflict(Rpc.AppendEntries append) {
        int index = append.prevLogIndex();
        for (LogEntry entry : append.entries()) {
            index++;
            if (index <= persistent.lastIndex()
                    && persistent.termAt(index) != entry.term()
                    && index <= commitIndex) {
                throw new IllegalStateException("node " + id + " refused to truncate committed index " + index);
            }
        }
    }

    private boolean advanceCommit() {
        int before = commitIndex;
        for (int index = persistent.lastIndex(); index > commitIndex; index--) {
            if (persistent.termAt(index) != persistent.currentTerm()) {
                continue;
            }
            if (replicationCount(index) * 2 > nodeCount) {
                commitIndex = index;
                break;
            }
        }
        if (commitIndex <= before) {
            return false;
        }
        applyCommitted();
        return true;
    }

    private int replicationCount(int index) {
        int count = 0;
        for (int peer = 0; peer < nodeCount; peer++) {
            if (matchIndex[peer] >= index) {
                count++;
            }
        }
        return count;
    }

    private void applyCommitted() {
        while (lastApplied < commitIndex) {
            lastApplied++;
            kv.apply(persistent.entryAt(lastApplied).command());
        }
    }

    private void replicateAll(int now) {
        for (int peer = 0; peer < nodeCount; peer++) {
            if (peer != id) {
                sendAppend(peer, now);
            }
        }
    }

    private void sendAppend(int peer, int now) {
        int next = Math.max(1, nextIndex[peer]);
        int prev = next - 1;
        List<LogEntry> entries = persistent.slice(next, persistent.lastIndex());
        outbound.send(id, peer, new Rpc.AppendEntries(
                persistent.currentTerm(),
                id,
                prev,
                persistent.termAt(prev),
                entries,
                commitIndex), now);
    }

    private void replyAppend(int to, boolean success, int prevLogIndex, int entryCount, int hint, int now) {
        outbound.send(id, to, new Rpc.AppendEntriesResponse(
                persistent.currentTerm(), success, prevLogIndex, entryCount, hint), now);
    }

    private boolean logUpToDate(long lastTerm, int lastIndex) {
        long mine = persistent.lastTerm();
        if (lastTerm != mine) {
            return lastTerm > mine;
        }
        return lastIndex >= persistent.lastIndex();
    }

    private boolean hasMajority(int count) {
        return count * 2 > nodeCount;
    }

    private void armElectionTimer(int now) {
        int jitter = electionJitter == 0 ? 0 : random.nextInt(electionJitter);
        long timeout = electionTimeoutMin
                + (long) id * separation
                + jitter
                + (long) consecutiveFailedElections * backoffStep;
        if (timeout > Integer.MAX_VALUE - now) {
            electionDeadline = Integer.MAX_VALUE;
        } else {
            electionDeadline = now + (int) timeout;
        }
    }

    private String logText() {
        StringBuilder text = new StringBuilder();
        text.append('[');
        List<LogEntry> entries = persistent.entries();
        for (int i = 0; i < entries.size(); i++) {
            if (i > 0) {
                text.append(", ");
            }
            LogEntry entry = entries.get(i);
            text.append(i + 1).append(':').append(entry.command().text()).append("@t").append(entry.term());
        }
        text.append(']');
        return text.toString();
    }
}
