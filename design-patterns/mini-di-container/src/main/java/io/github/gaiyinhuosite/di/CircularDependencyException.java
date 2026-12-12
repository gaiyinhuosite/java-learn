package io.github.gaiyinhuosite.di;

import java.util.List;

/**
 * Constructor or field injection looped back to a bean already being created. {@link #cycle()}
 * is the path with the repeated bean at both ends, for example {@code A -> B -> C -> A}.
 */
public final class CircularDependencyException extends ContainerException {

    private static final long serialVersionUID = 1L;

    private final String[] path;

    public CircularDependencyException(List<String> path) {
        super("Circular dependency: " + String.join(" -> ", path));
        this.path = path.toArray(String[]::new);
    }

    public List<String> path() {
        return List.of(path);
    }

    public String cycle() {
        return String.join(" -> ", path);
    }
}
