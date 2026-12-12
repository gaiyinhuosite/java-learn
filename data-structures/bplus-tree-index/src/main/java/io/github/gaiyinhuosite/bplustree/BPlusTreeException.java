package io.github.gaiyinhuosite.bplustree;

/** A snapshot could not be written, or the bytes on disk are not a valid index. */
public final class BPlusTreeException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public BPlusTreeException(String message) {
        super(message);
    }

    public BPlusTreeException(String message, Throwable cause) {
        super(message, cause);
    }
}
