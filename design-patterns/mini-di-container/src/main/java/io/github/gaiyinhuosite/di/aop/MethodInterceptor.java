package io.github.gaiyinhuosite.di.aop;

/**
 * One link in a method chain. Call {@link MethodInvocation#proceed()} to continue. Skipping
 * {@code proceed} skips the rest of the chain and the target.
 */
@FunctionalInterface
public interface MethodInterceptor {

    Object intercept(MethodInvocation invocation) throws Throwable;
}
