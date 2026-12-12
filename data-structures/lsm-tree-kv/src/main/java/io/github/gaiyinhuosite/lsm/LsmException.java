package io.github.gaiyinhuosite.lsm;

/** Corrupt file, failed I/O, or a store that is already open somewhere else. */
public final class LsmException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public LsmException(String message) {
        super(message);
    }

    public LsmException(String message, Throwable cause) {
        super(message, cause);
    }
}
