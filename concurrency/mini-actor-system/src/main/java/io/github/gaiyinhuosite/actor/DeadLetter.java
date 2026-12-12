package io.github.gaiyinhuosite.actor;

import java.util.Objects;

/**
 * A message that will not be handled by a live actor. Listeners are invoked synchronously on the
 * thread that discovered the dead letter, outside the mailbox lock.
 *
 * @param message payload, or the throwable passed to {@code replyFailure}; null when an ask is
 *     completed with a null value that nobody was waiting for
 * @param recipient path of the actor that did not handle it
 * @param sender path of the recorded sender, or {@code noSender}
 * @param reason one of the {@code REASON} constants, or {@link #DEAD_LETTERS} for the sink
 */
public record DeadLetter(Object message, String recipient, String sender, String reason) {

    /** {@code tell} or {@code ask} after the actor has terminated. */
    public static final String TERMINATED = "terminated";

    /** Queued behind a stop signal and drained without being handled. */
    public static final String STOPPED = "actor stopped";

    /** Bounded mailbox discarded this newcomer. See {@link Backpressure#DROP_NEW}. */
    public static final String DROPPED_NEW = "dropped newest";

    /** Bounded mailbox evicted this queued message. See {@link Backpressure#DROP_OLDEST}. */
    public static final String DROPPED_OLDEST = "dropped oldest";

    /** {@code reply} lost the race with a timeout, or the future was already completed. */
    public static final String LATE_REPLY = "late reply";

    /** {@code reply} when the current message is not an outstanding ask. */
    public static final String NO_ASK = "no pending ask";

    /** Sent straight to {@link ActorSystem#deadLetters()}. */
    public static final String DEAD_LETTERS = "dead letters";

    public DeadLetter {
        Objects.requireNonNull(recipient, "recipient");
        Objects.requireNonNull(sender, "sender");
        Objects.requireNonNull(reason, "reason");
    }
}
