package io.github.gaiyinhuosite.actor;

import java.util.concurrent.CompletableFuture;

/** Completes a future whose static type was erased by the mailbox. */
final class Futures {

    private Futures() {
    }

    @SuppressWarnings("unchecked")
    static boolean complete(CompletableFuture<?> future, Object value) {
        return ((CompletableFuture<Object>) future).complete(value);
    }
}
