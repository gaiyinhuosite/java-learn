package io.github.gaiyinhuosite.actor;

import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * How to build one actor. The factory is called from {@code actorOf} and again on every
 * {@link SupervisorStrategy#RESTART}. Return a new instance so fields start clean; {@code preStart}
 * can also reinitialize state held outside the instance.
 *
 * <p>A strategy set here wins over {@link Actor#supervisorStrategy()}.
 *
 * @param <T> message type
 */
public final class Props<T> {

    private final Supplier<Actor<T>> factory;
    private final Mailbox mailbox;
    private final SupervisorStrategy supervisor;

    private Props(Supplier<Actor<T>> factory, Mailbox mailbox, SupervisorStrategy supervisor) {
        this.factory = factory;
        this.mailbox = mailbox;
        this.supervisor = supervisor;
    }

    public static <T> Props<T> create(Supplier<Actor<T>> factory) {
        Objects.requireNonNull(factory, "factory");
        return new Props<>(factory, Mailbox.unbounded(), null);
    }

    public Props<T> withMailbox(Mailbox mailbox) {
        return new Props<>(factory, Objects.requireNonNull(mailbox, "mailbox"), supervisor);
    }

    public Props<T> withSupervisor(SupervisorStrategy supervisor) {
        return new Props<>(factory, mailbox, Objects.requireNonNull(supervisor, "supervisor"));
    }

    public Mailbox mailbox() {
        return mailbox;
    }

    /** Empty when the actor's own {@link Actor#supervisorStrategy()} is used. */
    public Optional<SupervisorStrategy> supervisor() {
        return Optional.ofNullable(supervisor);
    }

    Actor<T> newActor() {
        return factory.get();
    }

    SupervisorStrategy explicitSupervisor() {
        return supervisor;
    }
}
