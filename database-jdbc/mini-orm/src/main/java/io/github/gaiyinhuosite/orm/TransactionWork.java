package io.github.gaiyinhuosite.orm;

/**
 * Work that runs on the connection bound to the current thread. Throw to roll the unit back.
 * A nested call rolls back to a savepoint; the outer transaction stays open if the caller catches
 * that exception.
 */
@FunctionalInterface
public interface TransactionWork<T> {

    T run() throws Exception;
}
