package io.github.gaiyinhuosite.cron;

import java.time.ZonedDateTime;
import java.util.Optional;

/** A cron job registered with {@link CronScheduler}. */
public interface ScheduledTask {

    /** Stable id, either caller-supplied or generated as {@code task-N}. */
    String id();

    CronExpression expression();

    /**
     * Drops the job so it will not fire again. A run that has already started is allowed to finish.
     * Returns false when the job was already cancelled or the id is unknown.
     */
    boolean cancel();

    boolean isCancelled();

    /** Next fire time, or empty when the job is cancelled or will not fire again. */
    Optional<ZonedDateTime> nextFireTime();

    /** The most recent task failure. Cleared after a later successful run. */
    Optional<Throwable> lastError();
}
