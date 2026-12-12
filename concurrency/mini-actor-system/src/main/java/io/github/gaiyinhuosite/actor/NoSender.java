package io.github.gaiyinhuosite.actor;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;

/** Singleton stand-in for "this message has no sender". */
final class NoSender implements ActorRef<Object> {

    static final NoSender INSTANCE = new NoSender();

    private NoSender() {
    }

    @Override
    public void tell(Object message, ActorRef<?> sender) {
        throw new UnsupportedOperationException("noSender does not accept messages");
    }

    @Override
    public <R> CompletableFuture<R> ask(Object message, Duration timeout) {
        throw new UnsupportedOperationException("noSender does not accept messages");
    }

    @Override
    public String name() {
        return "noSender";
    }

    @Override
    public String path() {
        return "noSender";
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
