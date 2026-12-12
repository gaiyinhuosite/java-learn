package io.github.gaiyinhuosite.actor;

/**
 * The actor factory returned null, or {@code preStart} threw, before the actor ever became live.
 * {@code postStop} is not called. On a later restart, a failed {@code preStart} stops the actor
 * instead of throwing this from the original {@code tell}.
 */
public final class ActorInitializationException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final String path;

    public ActorInitializationException(String path, String message) {
        super(message + ": " + path);
        this.path = path;
    }

    public ActorInitializationException(String path, Throwable cause) {
        super("actor failed to start: " + path, cause);
        this.path = path;
    }

    public String path() {
        return path;
    }
}
