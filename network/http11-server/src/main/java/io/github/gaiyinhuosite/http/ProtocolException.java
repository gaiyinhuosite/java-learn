package io.github.gaiyinhuosite.http;

/**
 * A request we can answer with an error status and then close.
 *
 * <p>Closing matters: once a line or a body length is wrong, the next byte on this socket is not
 * a reliable start of another request.
 */
final class ProtocolException extends Exception {

    private static final long serialVersionUID = 1L;

    private final int status;
    private final String reason;
    private final String publicMessage;

    private ProtocolException(int status, String reason, String publicMessage) {
        super(publicMessage);
        this.status = status;
        this.reason = reason;
        this.publicMessage = publicMessage;
    }

    static ProtocolException of(int status, String publicMessage) {
        return new ProtocolException(status, HttpResponse.reasonPhrase(status), publicMessage);
    }

    HttpResponse toResponse() {
        return HttpResponse.text(status, reason, publicMessage);
    }
}
