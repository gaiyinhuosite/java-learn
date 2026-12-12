package io.github.gaiyinhuosite.orm;

/** A failed mapping or database call. The cause is the driver exception when there is one. */
public final class OrmException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public OrmException(String message) {
        super(message);
    }

    public OrmException(String message, Throwable cause) {
        super(message, cause);
    }
}
