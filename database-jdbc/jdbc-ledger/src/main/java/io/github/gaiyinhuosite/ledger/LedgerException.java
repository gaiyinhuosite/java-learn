package io.github.gaiyinhuosite.ledger;

import java.util.Objects;

/** A rejected ledger operation. {@link #error()} says which rule fired. */
public final class LedgerException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final LedgerError error;

    public LedgerException(LedgerError error, String message) {
        super(message);
        this.error = Objects.requireNonNull(error, "error");
    }

    public LedgerException(LedgerError error, String message, Throwable cause) {
        super(message, cause);
        this.error = Objects.requireNonNull(error, "error");
    }

    public LedgerError error() {
        return error;
    }
}
