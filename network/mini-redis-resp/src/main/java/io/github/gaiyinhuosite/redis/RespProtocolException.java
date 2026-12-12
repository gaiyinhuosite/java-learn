package io.github.gaiyinhuosite.redis;

/** Bytes already in the buffer cannot be a legal RESP2 value. The connection should close. */
public final class RespProtocolException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public RespProtocolException(String message) {
        super(message);
    }
}
