package io.github.gaiyinhuosite.actor;

/**
 * What to do when {@link Actor#onReceive} throws. The message that failed is not delivered again.
 * An in-flight {@code ask} for that message completes with the same exception.
 */
public enum SupervisorStrategy {

    /** Keep the current instance and its fields. Continue with the next message. */
    RESUME,

    /**
     * Run {@code postStop} on the current instance, ask the {@link Props} factory for a new one,
     * then {@code preStart}. The {@link ActorRef} stays valid. If the new {@code preStart} throws,
     * that generation is not given {@code postStop} and the actor stops.
     */
    RESTART,

    /** Drop the rest of the mailbox as dead letters, run {@code postStop}, and stop the ref. */
    STOP
}
