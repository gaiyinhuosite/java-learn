package io.github.gaiyinhuosite.redis;

/** The key exists and holds a different Redis type. Stack traces are omitted; this is a reply. */
final class WrongTypeException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    WrongTypeException() {
        super(null, null, false, false);
    }
}
