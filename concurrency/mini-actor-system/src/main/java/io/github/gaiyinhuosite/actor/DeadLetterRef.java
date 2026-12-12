package io.github.gaiyinhuosite.actor;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

/** Sink that turns every send into a dead letter. One per system. */
final class DeadLetterRef implements ActorRef<Object> {

    private ActorSystem system;

    void attach(ActorSystem attached) {
        this.system = attached;
    }

    @Override
    public void tell(Object message, ActorRef<?> sender) {
        Objects.requireNonNull(message, "message");
        ActorRef<?> from = sender == null ? ActorRef.noSender() : sender;
        system.publish(new DeadLetter(message, path(), from.path(), DeadLetter.DEAD_LETTERS));
    }

    @Override
    public <R> CompletableFuture<R> ask(Object message, Duration timeout) {
        Objects.requireNonNull(timeout, "timeout");
        if (timeout.isZero() || timeout.isNegative()) {
            throw new IllegalArgumentException("timeout must be positive");
        }
        tell(message, ActorRef.noSender());
        CompletableFuture<R> future = new CompletableFuture<>();
        future.completeExceptionally(new ActorTerminatedException(path()));
        return future;
    }

    @Override
    public String name() {
        return "deadLetters";
    }

    @Override
    public String path() {
        return "/" + system.name() + "/deadLetters";
    }

    @Override
    public boolean isTerminated() {
        return false;
    }

    @Override
    public int pendingMessages() {
        return 0;
    }

    @Override
    public String toString() {
        return path();
    }
}
