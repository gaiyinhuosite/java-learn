package io.github.gaiyinhuosite.di.demo;

import io.github.gaiyinhuosite.di.aop.MethodInterceptor;
import io.github.gaiyinhuosite.di.aop.MethodInvocation;

/** Prints the method name around the rest of the chain. Not itself a component. */
public final class TracingInterceptor implements MethodInterceptor {

    @Override
    public Object intercept(MethodInvocation invocation) throws Throwable {
        System.out.println("intercept " + invocation.method().getName());
        Object result = invocation.proceed();
        System.out.println("intercepted " + invocation.method().getName());
        return result;
    }
}
