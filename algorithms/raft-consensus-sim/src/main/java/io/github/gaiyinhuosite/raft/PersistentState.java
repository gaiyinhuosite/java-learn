package io.github.gaiyinhuosite.raft;

import java.util.ArrayList;
import java.util.List;

/**
 * State a restart must keep: {@code currentTerm}, {@code votedFor}, and the log. Index 0 is a
 * sentinel ({@code term 0}) so a consistency check at the start of the log always has a previous
 * entry. Real entries begin at index 1.
 */
public final class PersistentState {

    /** {@code votedFor} when this server has not voted in {@code currentTerm}. */
    public static final int NONE = -1;

    private long currentTerm;
    private int votedFor = NONE;
    private final List<LogEntry> log = new ArrayList<>();

    public PersistentState() {
        log.add(new LogEntry(0, new Command.NoOp()));
    }

    public long currentTerm() {
        return currentTerm;
    }

    public int votedFor() {
        return votedFor;
    }

    public int lastIndex() {
        return log.size() - 1;
    }

    public long lastTerm() {
        return log.get(log.size() - 1).term();
    }

    public long termAt(int index) {
        return entryAt(index).term();
    }

    public LogEntry entryAt(int index) {
        if (index < 0 || index >= log.size()) {
            throw new IllegalArgumentException("index " + index);
        }
        return log.get(index);
    }

    public boolean matches(int index, long term) {
        return index >= 0 && index <= lastIndex() && termAt(index) == term;
    }

    /** Log entries from index 1, in order. The sentinel is omitted. */
    public List<LogEntry> entries() {
        if (log.size() == 1) {
            return List.of();
        }
        return List.copyOf(log.subList(1, log.size()));
    }

    /**
     * Entries in {@code [fromInclusive, toInclusive]}. An empty slice when {@code fromInclusive} is
     * past {@code toInclusive} (a heartbeat).
     */
    public List<LogEntry> slice(int fromInclusive, int toInclusive) {
        if (fromInclusive > toInclusive) {
            return List.of();
        }
        if (fromInclusive < 1 || toInclusive > lastIndex()) {
            throw new IllegalArgumentException("slice " + fromInclusive + ".." + toInclusive);
        }
        return List.copyOf(log.subList(fromInclusive, toInclusive + 1));
    }

    void setCurrentTerm(long term) {
        if (term < currentTerm) {
            throw new IllegalArgumentException("term regression");
        }
        currentTerm = term;
    }

    void setVotedFor(int candidateId) {
        votedFor = candidateId;
    }

    void append(LogEntry entry) {
        log.add(entry);
    }

    /** Delete {@code index} and everything after it. Index 0 cannot be deleted. */
    void truncateFrom(int index) {
        if (index < 1) {
            throw new IllegalArgumentException("cannot truncate sentinel");
        }
        if (index > lastIndex()) {
            return;
        }
        log.subList(index, log.size()).clear();
    }

    /**
     * Where the leader should set {@code nextIndex} after a failed consistency check at
     * {@code prevLogIndex}. A short log asks for the first missing index. A term mismatch asks for
     * the first entry of that conflicting term, so the leader skips the whole term instead of one
     * entry at a time.
     */
    int conflictHint(int prevLogIndex) {
        if (prevLogIndex > lastIndex()) {
            return lastIndex() + 1;
        }
        if (prevLogIndex < 1) {
            return 1;
        }
        long term = termAt(prevLogIndex);
        int index = prevLogIndex;
        while (index > 1 && termAt(index - 1) == term) {
            index--;
        }
        return index;
    }

    /**
     * Append {@code entries} after a prefix that already matched. A conflicting suffix is deleted
     * first. Same index and term must carry the same command (log-matching property).
     */
    int appendResolved(int prevIndex, List<LogEntry> entries) {
        int index = prevIndex;
        for (LogEntry entry : entries) {
            index++;
            if (index <= lastIndex()) {
                LogEntry existing = log.get(index);
                if (existing.term() == entry.term()) {
                    if (!existing.command().equals(entry.command())) {
                        throw new IllegalStateException("same index and term but different command at " + index);
                    }
                    continue;
                }
                truncateFrom(index);
                log.add(entry);
            } else {
                log.add(entry);
            }
        }
        return index;
    }
}
