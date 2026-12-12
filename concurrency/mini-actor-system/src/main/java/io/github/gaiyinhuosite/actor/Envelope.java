package io.github.gaiyinhuosite.actor;

import java.util.Objects;
import java.util.concurrent.CompletableFuture;

/** One queued delivery. A stop envelope is a system signal and is not a user message. */
final class Envelope<T> {

    private final T message;
    private final CompletableFuture<?> ask;
    private final ActorRef<?> sender;
    private final boolean stop;

    private Envelope(T message, CompletableFuture<?> ask, ActorRef<?> sender, boolean stop) {
        this.message = message;
        this.ask = ask;
        this.sender = Objects.requireNonNull(sender, "sender");
        this.stop = stop;
    }

    static <T> Envelope<T> user(T message, CompletableFuture<?> ask, ActorRef<?> sender) {
        return new Envelope<>(message, ask, sender, false);
    }

    static <T> Envelope<T> stop() {
        return new Envelope<>(null, null, ActorRef.noSender(), true);
    }

    T message() {
        return message;
    }

    CompletableFuture<?> ask() {
        return ask;
    }

    ActorRef<?> sender() {
        return sender;
    }

    boolean isStop() {
        return stop;
    }
}
