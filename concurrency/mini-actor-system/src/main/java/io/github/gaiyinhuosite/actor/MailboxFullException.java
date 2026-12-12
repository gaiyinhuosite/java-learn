package io.github.gaiyinhuosite.actor;

/**
 * A bounded mailbox refused a message, or evicted an older {@code ask} to make room.
 * {@link Backpressure#REJECT} throws this from {@code tell}. The drop strategies complete an
 * {@code ask} with it and do not throw from {@code tell}.
 */
public final class MailboxFullException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final String path;

    public MailboxFullException(String path) {
        super("mailbox full: " + path);
        this.path = path;
    }

    public String path() {
        return path;
    }
}
