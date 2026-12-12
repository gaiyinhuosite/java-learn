package io.github.gaiyinhuosite.di.aop;

import io.github.gaiyinhuosite.di.ContainerException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Objects;

/**
 * One call moving through an interceptor chain toward the target method. {@link #proceed()}
 * advances one link. The argument array returned by {@link #arguments()} is a copy.
 */
public final class MethodInvocation {

    private final Object target;
    private final Method method;
    private final Object[] arguments;
    private final List<MethodInterceptor> chain;
    private int index;

    public MethodInvocation(Object target, Method method, Object[] arguments, List<MethodInterceptor> chain) {
        this.target = Objects.requireNonNull(target, "target");
        this.method = Objects.requireNonNull(method, "method");
        this.arguments = arguments == null ? new Object[0] : arguments.clone();
        this.chain = List.copyOf(Objects.requireNonNull(chain, "chain"));
    }

    public Object target() {
        return target;
    }

    /** Implementation method that carries the annotations and receives the call. */
    public Method method() {
        return method;
    }

    public Object[] arguments() {
        return arguments.clone();
    }

    public Object proceed() throws Throwable {
        if (index == chain.size()) {
            return invoke(method, target, arguments);
        }
        MethodInterceptor interceptor = chain.get(index);
        index++;
        return interceptor.intercept(this);
    }

    static Object invoke(Method method, Object target, Object[] arguments) throws Throwable {
        try {
            return method.invoke(target, arguments);
        } catch (InvocationTargetException ex) {
            Throwable cause = ex.getCause();
            if (cause == null) {
                throw new ContainerException("Method failed: " + method, ex);
            }
            throw cause;
        } catch (IllegalAccessException ex) {
            throw new ContainerException("Method failed: " + method, ex);
        }
    }
}
