package io.github.gaiyinhuosite.actor;

import java.time.Duration;

/** An {@code ask} was not completed before its timeout. A later {@code reply} becomes a dead letter. */
public final class AskTimeoutException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final String path;
    private final Duration timeout;

    public AskTimeoutException(String path, Duration timeout) {
        super("ask timed out after " + timeout.toMillis() + "ms: " + path);
        this.path = path;
        this.timeout = timeout;
    }

    public String path() {
        return path;
    }

    public Duration timeout() {
        return timeout;
    }
}
