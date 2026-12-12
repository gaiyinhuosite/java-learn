package io.github.gaiyinhuosite.actor;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;

/**
 * A handle used to send messages to one actor. Sending is thread-safe. The actor still handles
 * one message at a time, in the order the mailbox accepted them.
 *
 * @param <T> message type
 */
public interface ActorRef<T> {

    /**
     * Fire and forget. A full mailbox with {@link Backpressure#REJECT} throws
     * {@link MailboxFullException}. A stopped actor, or {@link Backpressure#DROP_NEW}, publishes a
     * {@link DeadLetter} and returns.
     */
    default void tell(T message) {
        tell(message, noSender());
    }

    /**
     * Fire and forget, recording {@code sender} so the actor can read {@code context.sender()}.
     * A null sender means {@link #noSender()}.
     */
    void tell(T message, ActorRef<?> sender);

    /**
     * Enqueues {@code message} and returns a future completed by {@code context.reply}. The future
     * fails with {@link AskTimeoutException} if it is not completed within {@code timeout}, with
     * {@link MailboxFullException} if the mailbox refuses the message, and with
     * {@link ActorTerminatedException} if the actor stops first. The timeout must be positive.
     */
    <R> CompletableFuture<R> ask(T message, Duration timeout);

    /** Actor name, unique inside its system. */
    String name();

    /** {@code /system/name}. */
    String path();

    /**
     * True once stop has begun. Messages already queued ahead of the stop signal may still run
     * before this flips to true.
     */
    boolean isTerminated();

    /** User messages waiting in the mailbox. The message being handled is not included. */
    int pendingMessages();

    /** A sender that discards replies. {@code tell} on it throws. */
    static ActorRef<Object> noSender() {
        return NoSender.INSTANCE;
    }
}
