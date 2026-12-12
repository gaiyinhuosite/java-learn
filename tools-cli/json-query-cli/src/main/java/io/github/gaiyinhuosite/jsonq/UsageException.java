package io.github.gaiyinhuosite.jsonq;

import java.io.Serial;

/** The arguments are not a valid invocation. The process should exit 2. */
public final class UsageException extends Exception {

    @Serial
    private static final long serialVersionUID = 1L;

    public UsageException(String message) {
        super(message);
    }
}
