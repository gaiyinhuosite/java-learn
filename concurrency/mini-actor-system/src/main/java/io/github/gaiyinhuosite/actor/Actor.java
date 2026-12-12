package io.github.gaiyinhuosite.actor;

/**
 * One message consumer. A single actor never runs {@link #onReceive} on two threads at once, and
 * messages that made it into the mailbox are delivered in enqueue order.
 *
 * <p>{@code actorOf} runs {@link #preStart} on the caller thread and returns only after it
 * finishes. Later messages, including {@link #preStart} and {@link #postStop} caused by a
 * restart, run on a dispatcher thread. Each successful {@code preStart} is paired with exactly
 * one {@code postStop}. If {@code preStart} throws, {@code postStop} is not called for that
 * attempt.
 *
 * @param <T> message type
 */
public interface Actor<T> {

    /**
     * Called once each time this instance becomes the live actor, before any message is delivered
     * to it.
     */
    default void preStart(ActorContext<T> context) throws Exception {
    }

    /**
     * Handles one message. Throw to ask the {@link SupervisorStrategy} what to do. The failing
     * message is not retried.
     */
    void onReceive(ActorContext<T> context, T message) throws Exception;

    /**
     * Called once after a successful {@link #preStart}, when this generation stops or restarts.
     * The mailbox no longer accepts messages; {@code context.self().tell} becomes a dead letter.
     */
    default void postStop(ActorContext<T> context) throws Exception {
    }

    /**
     * Used when {@link Props} does not set a strategy. The default restarts the actor with a new
     * instance from the factory.
     */
    default SupervisorStrategy supervisorStrategy() {
        return SupervisorStrategy.RESTART;
    }
}
