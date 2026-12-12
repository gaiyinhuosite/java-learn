package io.github.gaiyinhuosite.raft;

/** One Raft log record. Index is the position in {@link PersistentState}, starting at 1. */
public record LogEntry(long term, Command command) {
    public LogEntry {
        if (term < 0) {
            throw new IllegalArgumentException("term");
        }
        if (command == null) {
            throw new IllegalArgumentException("command");
        }
    }
}
