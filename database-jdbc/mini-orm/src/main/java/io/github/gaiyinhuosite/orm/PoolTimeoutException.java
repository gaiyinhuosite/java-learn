package io.github.gaiyinhuosite.orm;

/**
 * {@link SimpleConnectionPool#borrow()} waited until its deadline and every connection was still
 * checked out.
 */
public final class PoolTimeoutException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public PoolTimeoutException(String message) {
        super(message);
    }
}
