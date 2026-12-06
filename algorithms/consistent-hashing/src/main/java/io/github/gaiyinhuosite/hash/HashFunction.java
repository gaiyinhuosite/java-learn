package io.github.gaiyinhuosite.hash;

/** 64-bit hash of a string. The ring treats the result as a position on a circle. */
@FunctionalInterface
public interface HashFunction {
    long hash(String input);
}
