package io.github.gaiyinhuosite.hashring;

/**
 * 64-bit hash of a string. Rings treat the result as a position on a circle.
 *
 * <p>Implementations must be safe to call from several threads at once. A hash function must not
 * call back into the ring that is using it.
 */
@FunctionalInterface
public interface HashFunction {
    long hash(String input);
}
