package io.github.gaiyinhuosite.cron;

import java.io.Serial;

/**
 * A cron expression is invalid, or a valid expression has no firing time inside the search horizon.
 */
public final class CronException extends IllegalArgumentException {

    @Serial
    private static final long serialVersionUID = 1L;

    public CronException(String message) {
        super(message);
    }
}
