package io.github.gaiyinhuosite.di.aop;

/**
 * Aggregated timings for one method. {@link #method()} is {@code SimpleClass#name(Param,Param)}.
 * {@link #totalNanos()} sums every invocation, including those that threw.
 */
public record MethodTiming(String method, long invocations, long totalNanos) {
}
