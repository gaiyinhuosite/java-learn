package io.github.gaiyinhuosite.actor;

/**
 * What a bounded mailbox does when a user message arrives and the queue is already at capacity.
 * The message being handled does not occupy a slot. A stop signal does not occupy a slot and is
 * never discarded by these strategies.
 */
public enum Backpressure {

    /**
     * Refuse the incoming message. {@code tell} throws {@link MailboxFullException}. {@code ask}
     * completes with that exception. Nothing is published to dead letters; the caller still has
     * the message.
     */
    REJECT,

    /**
     * Discard the incoming message and publish it as a dead letter with
     * {@link DeadLetter#DROPPED_NEW}. {@code tell} returns. {@code ask} completes with
     * {@link MailboxFullException}.
     */
    DROP_NEW,

    /**
     * Discard the oldest queued user message (a stop signal is skipped) and enqueue the new one.
     * The discarded message is a dead letter with {@link DeadLetter#DROPPED_OLDEST}. If it was an
     * {@code ask}, that future completes with {@link MailboxFullException}.
     */
    DROP_OLDEST
}
