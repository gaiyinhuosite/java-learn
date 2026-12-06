package io.github.gaiyinhuosite.cache;

/**
 * Called after the cache releases its lock. The listener may call back into the cache.
 * An exception aborts the rest of that batch and is thrown to the caller; the map change
 * that produced the notification has already happened.
 */
@FunctionalInterface
public interface RemovalListener<K, V> {
    void onRemoval(RemovalNotification<K, V> notification);
}
