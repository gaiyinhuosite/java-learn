package io.github.gaiyinhuosite.actor;

/** An {@code ask} targeted an actor that had already stopped, or was drained because it stopped. */
public final class ActorTerminatedException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final String path;

    public ActorTerminatedException(String path) {
        super("actor terminated: " + path);
        this.path = path;
    }

    public String path() {
        return path;
    }
}
