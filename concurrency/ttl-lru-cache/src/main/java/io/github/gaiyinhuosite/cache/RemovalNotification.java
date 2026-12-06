package io.github.gaiyinhuosite.cache;

import java.util.Objects;

/** One entry that left the cache, with the value it held at that moment. */
public record RemovalNotification<K, V>(K key, V value, RemovalCause cause) {
    public RemovalNotification {
        Objects.requireNonNull(cause, "cause");
    }
}
