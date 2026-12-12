package io.github.gaiyinhuosite.redis;

/** A string the command needed as a 64-bit integer was not one, or the arithmetic overflowed. */
final class NotIntegerException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    NotIntegerException() {
        super(null, null, false, false);
    }
}
