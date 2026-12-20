package io.github.gaiyinhuosite.dns;

public final class DnsException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public DnsException(String message) {
        super(message);
    }

    public DnsException(String message, Throwable cause) {
        super(message, cause);
    }
}
