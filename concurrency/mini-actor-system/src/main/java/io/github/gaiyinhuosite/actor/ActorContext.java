package io.github.gaiyinhuosite.actor;

/**
 * What an actor can see while it is running. {@link #sender()} and {@link #reply(Object)} refer
 * to the message currently being handled. Outside {@code onReceive} the sender is
 * {@link ActorRef#noSender()} and a reply becomes a dead letter.
 *
 * @param <T> message type of this actor
 */
public interface ActorContext<T> {

    /** This actor. Safe to publish from {@code preStart}. */
    ActorRef<T> self();

    /**
     * Who sent the current message. {@code tell} without a sender, and {@code ask}, both show
     * {@link ActorRef#noSender()}. Put a typed reply address in the message when the sender must
     * receive a normal message back.
     */
    ActorRef<?> sender();

    /** The system this actor belongs to. */
    ActorSystem system();

    /**
     * Completes the {@code ask} that delivered the current message. A second reply, a reply after
     * the ask timed out, or a reply to a plain {@code tell}, is published as a dead letter.
     */
    void reply(Object value);

    /**
     * Fails the current {@code ask}. The same dead-letter rules as {@link #reply(Object)} apply
     * when there is nothing left to complete.
     */
    void replyFailure(Throwable failure);

    /**
     * Enqueues a stop signal after the messages already in the mailbox. Those messages are still
     * handled; anything queued after the signal becomes a dead letter, then {@code postStop} runs.
     */
    void stop();
}
