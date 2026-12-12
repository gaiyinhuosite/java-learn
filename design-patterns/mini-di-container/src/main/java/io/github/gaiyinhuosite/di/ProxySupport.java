package io.github.gaiyinhuosite.di;

import io.github.gaiyinhuosite.di.annotation.Intercepted;
import io.github.gaiyinhuosite.di.annotation.Timed;
import io.github.gaiyinhuosite.di.aop.MethodInterceptor;
import io.github.gaiyinhuosite.di.aop.MethodInvocation;
import java.lang.annotation.Annotation;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * JDK dynamic proxy around a bean whose methods carry {@link Intercepted} or {@link Timed}.
 * The chain is container interceptors, then {@code @Intercepted} classes, then the shared
 * {@code TimingInterceptor}. Methods with neither annotation call the target directly.
 */
final class ProxySupport {

    private ProxySupport() {
    }

    static Object create(Object raw, MiniContainer container) {
        Class<?> impl = raw.getClass();
        Set<Class<?>> interfaces = publicInterfaces(impl);
        if (interfaces.isEmpty()) {
            if (declaresInterception(impl)) {
                throw new ContainerException(impl.getName()
                        + " uses @Intercepted or @Timed but does not implement a public interface");
            }
            return raw;
        }
        Map<String, Method> targets = new HashMap<>();
        Map<String, List<MethodInterceptor>> chains = new HashMap<>();
        boolean intercepts = false;
        for (Class<?> iface : interfaces) {
            for (Method method : iface.getMethods()) {
                if (Modifier.isStatic(method.getModifiers())) {
                    continue;
                }
                String key = signature(method);
                if (targets.containsKey(key)) {
                    continue;
                }
                Method target = findImplementation(impl, method);
                List<MethodInterceptor> chain = buildChain(container, method, target);
                targets.put(key, target);
                chains.put(key, chain);
                if (!chain.isEmpty()) {
                    intercepts = true;
                }
            }
        }
        if (!intercepts) {
            return raw;
        }
        ClassLoader loader = impl.getClassLoader();
        if (loader == null) {
            loader = ProxySupport.class.getClassLoader();
        }
        InvocationHandler handler = new Handler(impl, raw, targets, chains);
        try {
            return Proxy.newProxyInstance(loader, interfaces.toArray(Class<?>[]::new), handler);
        } catch (IllegalArgumentException ex) {
            throw new ContainerException("Cannot proxy " + impl.getName(), ex);
        }
    }

    private static List<MethodInterceptor> buildChain(MiniContainer container, Method iface, Method target) {
        Intercepted intercepted = annotation(target, iface, Intercepted.class);
        Timed timed = annotation(target, iface, Timed.class);
        if (intercepted == null && timed == null) {
            return List.of();
        }
        List<MethodInterceptor> chain = new ArrayList<>(container.globalInterceptors());
        if (intercepted != null) {
            for (Class<? extends MethodInterceptor> type : intercepted.value()) {
                chain.add(container.provideInterceptor(type));
            }
        }
        if (timed != null) {
            chain.add(container.timings());
        }
        return List.copyOf(chain);
    }

    private static <A extends Annotation> A annotation(Method target, Method iface, Class<A> type) {
        A found = target.getAnnotation(type);
        if (found != null || target.equals(iface)) {
            return found;
        }
        return iface.getAnnotation(type);
    }

    private static boolean declaresInterception(Class<?> impl) {
        for (Class<?> type = impl; type != null && type != Object.class; type = type.getSuperclass()) {
            for (Method method : type.getDeclaredMethods()) {
                if (method.isAnnotationPresent(Timed.class) || method.isAnnotationPresent(Intercepted.class)) {
                    return true;
                }
            }
            for (Class<?> iface : type.getInterfaces()) {
                if (ifaceDeclares(iface)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean ifaceDeclares(Class<?> iface) {
        for (Method method : iface.getMethods()) {
            if (method.isAnnotationPresent(Timed.class) || method.isAnnotationPresent(Intercepted.class)) {
                return true;
            }
        }
        return false;
    }

    private static Method findImplementation(Class<?> impl, Method ifaceMethod) {
        String name = ifaceMethod.getName();
        Class<?>[] parameters = ifaceMethod.getParameterTypes();
        for (Class<?> type = impl; type != null && type != Object.class; type = type.getSuperclass()) {
            for (Method method : type.getDeclaredMethods()) {
                if (method.isBridge() || method.isSynthetic()) {
                    continue;
                }
                if (method.getName().equals(name) && Arrays.equals(method.getParameterTypes(), parameters)) {
                    method.setAccessible(true);
                    return method;
                }
            }
        }
        ifaceMethod.setAccessible(true);
        return ifaceMethod;
    }

    private static String signature(Method method) {
        return method.getName() + Arrays.toString(method.getParameterTypes());
    }

    private static Set<Class<?>> publicInterfaces(Class<?> impl) {
        LinkedHashSet<Class<?>> interfaces = new LinkedHashSet<>();
        collectInterfaces(impl, interfaces);
        return interfaces;
    }

    private static void collectInterfaces(Class<?> type, LinkedHashSet<Class<?>> into) {
        if (type == null || type == Object.class) {
            return;
        }
        for (Class<?> iface : type.getInterfaces()) {
            if (isProxyInterface(iface)) {
                into.add(iface);
            }
            collectInterfaces(iface, into);
        }
        collectInterfaces(type.getSuperclass(), into);
    }

    private static boolean isProxyInterface(Class<?> iface) {
        if (!Modifier.isPublic(iface.getModifiers())) {
            return false;
        }
        String name = iface.getName();
        return !"java.io.Serializable".equals(name) && !"java.lang.Cloneable".equals(name);
    }

    private static final class Handler implements InvocationHandler {
        private final Class<?> impl;
        private final Object raw;
        private final Map<String, Method> targets;
        private final Map<String, List<MethodInterceptor>> chains;

        private Handler(
                Class<?> impl,
                Object raw,
                Map<String, Method> targets,
                Map<String, List<MethodInterceptor>> chains) {
            this.impl = impl;
            this.raw = raw;
            this.targets = targets;
            this.chains = chains;
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            if (method.getDeclaringClass() == Object.class) {
                return objectCall(proxy, method, args);
            }
            String key = signature(method);
            Method target = targets.get(key);
            if (target == null) {
                throw new ContainerException("No target for " + method);
            }
            Object[] arguments = args == null ? new Object[0] : args;
            List<MethodInterceptor> chain = chains.get(key);
            if (chain == null) {
                chain = List.of();
            }
            return new MethodInvocation(raw, target, arguments, chain).proceed();
        }

        private Object objectCall(Object proxy, Method method, Object[] args) {
            return switch (method.getName()) {
                case "toString" -> impl.getSimpleName() + "@proxy";
                case "hashCode" -> System.identityHashCode(proxy);
                case "equals" -> proxy == args[0];
                default -> throw new ContainerException("Unsupported Object method " + method.getName());
            };
        }
    }
}
