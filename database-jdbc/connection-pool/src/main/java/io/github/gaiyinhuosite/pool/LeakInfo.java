package io.github.gaiyinhuosite.pool;

import java.util.Objects;

/**
 * One checkout that outlived the leak threshold. The stack is the borrower thread at
 * {@link MiniDataSource#getConnection()}, copied so a listener cannot change the pool's copy.
 */
public final class LeakInfo {

    private final String threadName;
    private final long borrowedForMs;
    private final StackTraceElement[] stackTrace;

    public LeakInfo(String threadName, long borrowedForMs, StackTraceElement[] stackTrace) {
        this.threadName = Objects.requireNonNull(threadName, "threadName");
        if (borrowedForMs < 0L) {
            throw new IllegalArgumentException("borrowedForMs");
        }
        this.borrowedForMs = borrowedForMs;
        this.stackTrace = stackTrace == null ? new StackTraceElement[0] : stackTrace.clone();
    }

    public String threadName() {
        return threadName;
    }

    public long borrowedForMs() {
        return borrowedForMs;
    }

    public StackTraceElement[] stackTrace() {
        return stackTrace.clone();
    }
}
