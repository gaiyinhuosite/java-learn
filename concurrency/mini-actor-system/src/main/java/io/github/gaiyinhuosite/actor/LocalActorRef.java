package io.github.gaiyinhuosite.actor;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;

/** Ref for an actor that lives in this process. Bound after the cell exists so neither constructor leaks {@code this}. */
final class LocalActorRef<T> implements ActorRef<T> {

    private final AtomicReference<ActorCell<T>> cell = new AtomicReference<>();

    void bind(ActorCell<T> bound) {
        if (!cell.compareAndSet(null, bound)) {
            throw new IllegalStateException("actor ref is already bound");
        }
    }

    ActorCell<T> cell() {
        return require();
    }

    @Override
    public void tell(T message, ActorRef<?> sender) {
        require().tell(message, sender);
    }

    @Override
    public <R> CompletableFuture<R> ask(T message, Duration timeout) {
        return require().ask(message, timeout);
    }

    @Override
    public String name() {
        return require().name();
    }

    @Override
    public String path() {
        return require().path();
    }

    @Override
    public boolean isTerminated() {
        return require().isTerminated();
    }

    @Override
    public int pendingMessages() {
        return require().pendingMessages();
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof LocalActorRef<?> other)) {
            return false;
        }
        return require() == other.require();
    }

    @Override
    public int hashCode() {
        return System.identityHashCode(require());
    }

    @Override
    public String toString() {
        ActorCell<T> bound = cell.get();
        return bound == null ? "actor://unbound" : bound.path();
    }

    private ActorCell<T> require() {
        ActorCell<T> bound = cell.get();
        if (bound == null) {
            throw new IllegalStateException("actor ref is not bound");
        }
        return bound;
    }
}
