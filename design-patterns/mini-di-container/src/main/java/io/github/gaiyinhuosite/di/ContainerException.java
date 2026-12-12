package io.github.gaiyinhuosite.di;

/**
 * A container rejected a registration, a lifecycle method, or a reflective call. Binding and
 * cycle failures use the more specific subclasses.
 */
public class ContainerException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public ContainerException(String message) {
        super(message);
    }

    public ContainerException(String message, Throwable cause) {
        super(message, cause);
    }
}
