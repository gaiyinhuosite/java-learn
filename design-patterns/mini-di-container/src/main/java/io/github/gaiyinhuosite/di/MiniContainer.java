package io.github.gaiyinhuosite.di;

import io.github.gaiyinhuosite.di.BeanDefinition.Scope;
import io.github.gaiyinhuosite.di.annotation.Component;
import io.github.gaiyinhuosite.di.annotation.Inject;
import io.github.gaiyinhuosite.di.annotation.PostConstruct;
import io.github.gaiyinhuosite.di.annotation.PreDestroy;
import io.github.gaiyinhuosite.di.annotation.Prototype;
import io.github.gaiyinhuosite.di.annotation.Qualifier;
import io.github.gaiyinhuosite.di.annotation.Singleton;
import io.github.gaiyinhuosite.di.aop.MethodInterceptor;
import io.github.gaiyinhuosite.di.aop.TimingInterceptor;
import java.lang.annotation.Annotation;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Parameter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Annotation-driven container with constructor injection and a JDK dynamic-proxy interceptor chain.
 *
 * <p>Register a concrete class with {@link #register(Class)}, bind an implementation with
 * {@link #register(Class, Class)}, or {@link #scan(String)} a package for {@link Component}.
 * {@link #get(Class)} returns the singleton (the default scope) or a new {@link Prototype}.
 * Constructor parameters are resolved first. {@link Inject} fields are filled next, then
 * {@link PostConstruct} methods run. {@link #close()} runs {@link PreDestroy} in reverse
 * initialization order.
 *
 * <p>A dependency that loops back to a bean still under construction throws
 * {@link CircularDependencyException} with the path, for example {@code A -> B -> C -> A}.
 * Several matches throw {@link AmbiguousBindingException}. None throw {@link MissingBindingException}.
 * Put {@link Qualifier} on the implementation and on the injection point to choose.
 *
 * <p>{@link io.github.gaiyinhuosite.di.annotation.Intercepted} and
 * {@link io.github.gaiyinhuosite.di.annotation.Timed} methods are wrapped when the bean is
 * requested as a public interface. {@link #timings()} is the shared timer. Container-level
 * interceptors added with {@link #addInterceptor} sit outside the method's own interceptors.
 * The chain is captured when the bean is created.
 *
 * <p>Singleton creation holds one reentrant lock, so concurrent {@code get} of the same type
 * constructs it once. Constructors and lifecycle methods run on that thread while the lock is
 * held; they must not wait for another thread that needs this container.
 * {@link #instance(Class, Object)} stores a caller-built object and does not inject or destroy it.
 */
public final class MiniContainer implements AutoCloseable {

    private final ReentrantLock lock = new ReentrantLock();
    private final List<BeanDefinition> definitions = new ArrayList<>();
    private final Map<BeanDefinition, Instance> singletons = new HashMap<>();
    private final List<Object> managed = new ArrayList<>();
    private final List<MethodInterceptor> interceptors = new ArrayList<>();
    private final TimingInterceptor timing = new TimingInterceptor();
    private final ThreadLocal<ArrayDeque<BeanDefinition>> creating = ThreadLocal.withInitial(ArrayDeque::new);
    private boolean closing;
    private boolean closed;

    public MiniContainer scan(String basePackage) {
        Objects.requireNonNull(basePackage, "basePackage");
        if (basePackage.isBlank()) {
            throw new ContainerException("basePackage is blank");
        }
        lock.lock();
        try {
            ensureOpen();
            for (Class<?> type : ClasspathScanner.components(basePackage)) {
                registerUnlocked(type, null);
            }
            return this;
        } finally {
            lock.unlock();
        }
    }

    public MiniContainer register(Class<?> implementation) {
        Objects.requireNonNull(implementation, "implementation");
        lock.lock();
        try {
            ensureOpen();
            registerUnlocked(implementation, null);
            return this;
        } finally {
            lock.unlock();
        }
    }

    public <T> MiniContainer register(Class<T> type, Class<? extends T> implementation) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(implementation, "implementation");
        if (!type.isAssignableFrom(implementation)) {
            throw new ContainerException(implementation.getName() + " does not implement " + type.getName());
        }
        return register(implementation);
    }

    public <T> MiniContainer register(Class<T> type, String qualifier, Class<? extends T> implementation) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(qualifier, "qualifier");
        Objects.requireNonNull(implementation, "implementation");
        if (qualifier.isBlank()) {
            throw new ContainerException("qualifier is blank");
        }
        if (!type.isAssignableFrom(implementation)) {
            throw new ContainerException(implementation.getName() + " does not implement " + type.getName());
        }
        lock.lock();
        try {
            ensureOpen();
            registerUnlocked(implementation, qualifier);
            return this;
        } finally {
            lock.unlock();
        }
    }

    public <T> MiniContainer instance(Class<T> type, T instance) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(instance, "instance");
        return storeInstance(type, annotatedQualifier(instance.getClass()), instance);
    }

    public <T> MiniContainer instance(Class<T> type, String qualifier, T instance) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(qualifier, "qualifier");
        Objects.requireNonNull(instance, "instance");
        if (qualifier.isBlank()) {
            throw new ContainerException("qualifier is blank");
        }
        return storeInstance(type, qualifier, instance);
    }

    public <T> T get(Class<T> type) {
        return get(type, null);
    }

    public <T> T get(Class<T> type, String qualifier) {
        Objects.requireNonNull(type, "type");
        lock.lock();
        try {
            if (closed) {
                throw new ContainerException("Container is closed");
            }
            return getUnlocked(type, qualifier);
        } finally {
            lock.unlock();
        }
    }

    /** Applied, outer first, to every {@code @Intercepted} or {@code @Timed} method created afterwards. */
    public MiniContainer addInterceptor(MethodInterceptor interceptor) {
        Objects.requireNonNull(interceptor, "interceptor");
        lock.lock();
        try {
            ensureOpen();
            interceptors.add(interceptor);
            return this;
        } finally {
            lock.unlock();
        }
    }

    public TimingInterceptor timings() {
        return timing;
    }

    /**
     * Runs {@link PreDestroy} on container-created beans, last initialized first. A second call
     * does nothing. A callback may still {@code get} a bean that already exists. One callback
     * throwing does not skip the remaining beans; the first failure is propagated and the others
     * are {@linkplain Throwable#addSuppressed suppressed}.
     */
    @Override
    public void close() {
        lock.lock();
        try {
            if (closed || closing) {
                return;
            }
            closing = true;
            List<Object> snapshot = new ArrayList<>(managed);
            RuntimeException failure = null;
            for (int i = snapshot.size() - 1; i >= 0; i--) {
                try {
                    invokeHooks(snapshot.get(i), PreDestroy.class, true);
                } catch (RuntimeException ex) {
                    if (failure == null) {
                        failure = ex;
                    } else {
                        failure.addSuppressed(ex);
                    }
                }
            }
            closed = true;
            if (failure != null) {
                throw failure;
            }
        } finally {
            lock.unlock();
        }
    }

    List<MethodInterceptor> globalInterceptors() {
        return List.copyOf(interceptors);
    }

    MethodInterceptor provideInterceptor(Class<? extends MethodInterceptor> type) {
        List<BeanDefinition> matches = new ArrayList<>();
        for (BeanDefinition definition : definitions) {
            if (definition.impl == type) {
                matches.add(definition);
            }
        }
        if (matches.size() > 1) {
            throw new AmbiguousBindingException(type, null, describe(matches), requester());
        }
        if (matches.size() == 1) {
            return getUnlocked(type, matches.get(0).qualifier);
        }
        try {
            Constructor<? extends MethodInterceptor> constructor = type.getDeclaredConstructor();
            constructor.setAccessible(true);
            return constructor.newInstance();
        } catch (NoSuchMethodException ex) {
            throw new ContainerException(type.getName() + " has no no-arg constructor and is not registered", ex);
        } catch (InvocationTargetException ex) {
            Throwable cause = ex.getCause() == null ? ex : ex.getCause();
            if (cause instanceof RuntimeException runtime) {
                throw runtime;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            throw new ContainerException("Cannot create interceptor " + type.getName(), cause);
        } catch (InstantiationException | IllegalAccessException ex) {
            throw new ContainerException("Cannot create interceptor " + type.getName(), ex);
        }
    }

    private <T> MiniContainer storeInstance(Class<T> type, String qualifier, T instance) {
        if (!type.isInstance(instance)) {
            throw new ContainerException(instance.getClass().getName() + " is not a " + type.getName());
        }
        lock.lock();
        try {
            ensureOpen();
            Class<?> impl = instance.getClass();
            rejectDuplicate(impl);
            BeanDefinition definition = new BeanDefinition(impl, qualifier, Scope.SINGLETON, instance);
            definitions.add(definition);
            singletons.put(definition, new Instance(instance, instance));
            return this;
        } finally {
            lock.unlock();
        }
    }

    private void registerUnlocked(Class<?> implementation, String explicitQualifier) {
        requireConcrete(implementation);
        String annotated = annotatedQualifier(implementation);
        if (explicitQualifier != null && annotated != null && !explicitQualifier.equals(annotated)) {
            throw new ContainerException(implementation.getName() + " is qualified as " + annotated
                    + ", not " + explicitQualifier);
        }
        if (implementation.isAnnotationPresent(Singleton.class)
                && implementation.isAnnotationPresent(Prototype.class)) {
            throw new ContainerException(implementation.getName() + " has both @Singleton and @Prototype");
        }
        validateConstructors(implementation);
        validateFields(implementation);
        validateHooks(implementation);
        rejectDuplicate(implementation);
        String qualifier = explicitQualifier != null ? explicitQualifier : annotated;
        Scope scope = implementation.isAnnotationPresent(Prototype.class) ? Scope.PROTOTYPE : Scope.SINGLETON;
        definitions.add(new BeanDefinition(implementation, qualifier, scope, null));
    }

    private void rejectDuplicate(Class<?> implementation) {
        for (BeanDefinition existing : definitions) {
            if (existing.impl == implementation) {
                throw new ContainerException(implementation.getName() + " is already registered");
            }
        }
    }

    private static void requireConcrete(Class<?> implementation) {
        if (implementation.isInterface()
                || implementation.isAnnotation()
                || implementation.isEnum()
                || implementation.isArray()
                || implementation.isPrimitive()
                || Modifier.isAbstract(implementation.getModifiers())
                || implementation.isLocalClass()
                || implementation.isAnonymousClass()) {
            throw new ContainerException(implementation.getName() + " cannot be instantiated");
        }
        if (implementation.isMemberClass() && !Modifier.isStatic(implementation.getModifiers())) {
            throw new ContainerException(implementation.getName() + " is not a static member class");
        }
    }

    private static String annotatedQualifier(Class<?> impl) {
        Qualifier qualifier = impl.getAnnotation(Qualifier.class);
        if (qualifier != null) {
            return qualifier.value();
        }
        Component component = impl.getAnnotation(Component.class);
        if (component != null && !component.value().isBlank()) {
            return component.value();
        }
        return null;
    }

    private <T> T getUnlocked(Class<T> type, String qualifier) {
        BeanDefinition definition = resolve(type, qualifier);
        if (definition.scope == Scope.SINGLETON || definition.preset != null) {
            Instance cached = singletons.get(definition);
            if (cached != null) {
                return expose(cached, type);
            }
        }
        if (closing) {
            throw new ContainerException("Container is closed");
        }
        Instance created = create(definition);
        if (definition.scope == Scope.SINGLETON) {
            singletons.put(definition, created);
        }
        return expose(created, type);
    }

    private BeanDefinition resolve(Class<?> type, String qualifier) {
        if (type.isPrimitive() || type.isArray()) {
            throw new MissingBindingException(type, qualifier, requester());
        }
        List<BeanDefinition> matches = new ArrayList<>();
        for (BeanDefinition definition : definitions) {
            if (!type.isAssignableFrom(definition.impl)) {
                continue;
            }
            if (qualifier != null && !qualifier.equals(definition.qualifier)) {
                continue;
            }
            matches.add(definition);
        }
        if (matches.isEmpty()) {
            throw new MissingBindingException(type, qualifier, requester());
        }
        if (matches.size() > 1) {
            throw new AmbiguousBindingException(type, qualifier, describe(matches), requester());
        }
        return matches.get(0);
    }

    private Instance create(BeanDefinition definition) {
        ArrayDeque<BeanDefinition> stack = creating.get();
        for (BeanDefinition current : stack) {
            if (current == definition) {
                throw cycle(definition);
            }
        }
        stack.addLast(definition);
        try {
            Object raw = construct(definition);
            injectFields(raw);
            invokeHooks(raw, PostConstruct.class, false);
            Object proxy = ProxySupport.create(raw, this);
            managed.add(raw);
            return new Instance(raw, proxy);
        } finally {
            stack.removeLast();
            if (stack.isEmpty()) {
                creating.remove();
            }
        }
    }

    private CircularDependencyException cycle(BeanDefinition repeated) {
        List<String> path = new ArrayList<>();
        boolean started = false;
        for (BeanDefinition item : creating.get()) {
            if (item == repeated) {
                started = true;
            }
            if (started) {
                path.add(item.display());
            }
        }
        path.add(repeated.display());
        return new CircularDependencyException(path);
    }

    private String requester() {
        ArrayDeque<BeanDefinition> stack = creating.get();
        if (stack.isEmpty()) {
            return null;
        }
        return stack.peekLast().display();
    }

    private Object construct(BeanDefinition definition) {
        Constructor<?> constructor = selectConstructor(definition.impl);
        constructor.setAccessible(true);
        Parameter[] parameters = constructor.getParameters();
        Object[] args = new Object[parameters.length];
        for (int i = 0; i < parameters.length; i++) {
            Qualifier qualifier = parameters[i].getAnnotation(Qualifier.class);
            args[i] = getUnlocked(parameters[i].getType(), qualifier == null ? null : qualifier.value());
        }
        try {
            return constructor.newInstance(args);
        } catch (InvocationTargetException ex) {
            Throwable cause = ex.getCause() == null ? ex : ex.getCause();
            if (cause instanceof RuntimeException runtime) {
                throw runtime;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            throw new ContainerException("Constructor failed for " + definition.impl.getName(), cause);
        } catch (InstantiationException | IllegalAccessException ex) {
            throw new ContainerException("Constructor failed for " + definition.impl.getName(), ex);
        }
    }

    private void injectFields(Object target) {
        for (Class<?> type : hierarchy(target.getClass())) {
            for (Field field : type.getDeclaredFields()) {
                if (field.isSynthetic() || !field.isAnnotationPresent(Inject.class)) {
                    continue;
                }
                Qualifier qualifier = field.getAnnotation(Qualifier.class);
                Object value = getUnlocked(field.getType(), qualifier == null ? null : qualifier.value());
                field.setAccessible(true);
                try {
                    field.set(target, value);
                } catch (IllegalAccessException ex) {
                    throw new ContainerException("Cannot inject " + field.getName(), ex);
                }
            }
        }
    }

    private static void invokeHooks(Object target, Class<? extends Annotation> marker, boolean reverse) {
        List<Method> methods = new ArrayList<>();
        for (Class<?> type : hierarchy(target.getClass())) {
            List<Method> level = new ArrayList<>();
            for (Method method : type.getDeclaredMethods()) {
                if (method.isSynthetic() || method.isBridge()) {
                    continue;
                }
                if (method.isAnnotationPresent(marker)) {
                    level.add(method);
                }
            }
            level.sort(Comparator.comparing(Method::getName));
            methods.addAll(level);
        }
        if (reverse) {
            Collections.reverse(methods);
        }
        for (Method method : methods) {
            method.setAccessible(true);
            try {
                method.invoke(target);
            } catch (InvocationTargetException ex) {
                Throwable cause = ex.getCause() == null ? ex : ex.getCause();
                if (cause instanceof RuntimeException runtime) {
                    throw runtime;
                }
                if (cause instanceof Error error) {
                    throw error;
                }
                throw new ContainerException("Lifecycle method failed: " + method.getName(), cause);
            } catch (IllegalAccessException ex) {
                throw new ContainerException("Lifecycle method failed: " + method.getName(), ex);
            }
        }
    }

    private static List<Class<?>> hierarchy(Class<?> leaf) {
        List<Class<?>> types = new ArrayList<>();
        for (Class<?> type = leaf; type != null && type != Object.class; type = type.getSuperclass()) {
            types.add(type);
        }
        Collections.reverse(types);
        return types;
    }

    private static void validateConstructors(Class<?> implementation) {
        selectConstructor(implementation);
    }

    private static Constructor<?> selectConstructor(Class<?> implementation) {
        Constructor<?>[] constructors = implementation.getDeclaredConstructors();
        List<Constructor<?>> injected = new ArrayList<>();
        for (Constructor<?> constructor : constructors) {
            if (constructor.isAnnotationPresent(Inject.class)) {
                injected.add(constructor);
            }
        }
        if (injected.size() > 1) {
            throw new ContainerException(implementation.getName() + " has " + injected.size() + " @Inject constructors");
        }
        if (injected.size() == 1) {
            return injected.get(0);
        }
        if (constructors.length == 1) {
            return constructors[0];
        }
        throw new ContainerException(implementation.getName() + " has multiple constructors; mark one with @Inject");
    }

    private static void validateFields(Class<?> implementation) {
        for (Class<?> type = implementation; type != null && type != Object.class; type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                if (field.isSynthetic() || !field.isAnnotationPresent(Inject.class)) {
                    continue;
                }
                String where = field.getDeclaringClass().getName() + "." + field.getName();
                if (Modifier.isStatic(field.getModifiers())) {
                    throw new ContainerException(where + " is static");
                }
                if (Modifier.isFinal(field.getModifiers())) {
                    throw new ContainerException(where + " is final; use constructor injection");
                }
            }
        }
    }

    private static void validateHooks(Class<?> implementation) {
        for (Class<?> type = implementation; type != null && type != Object.class; type = type.getSuperclass()) {
            for (Method method : type.getDeclaredMethods()) {
                if (method.isSynthetic() || method.isBridge()) {
                    continue;
                }
                if (!method.isAnnotationPresent(PostConstruct.class) && !method.isAnnotationPresent(PreDestroy.class)) {
                    continue;
                }
                if (method.getParameterCount() != 0 || Modifier.isStatic(method.getModifiers())) {
                    throw new ContainerException(method.getDeclaringClass().getName() + "." + method.getName()
                            + " must be a no-arg instance method");
                }
            }
        }
    }

    private static List<String> describe(List<BeanDefinition> matches) {
        return matches.stream().map(BeanDefinition::display).sorted().toList();
    }

    private static <T> T expose(Instance instance, Class<T> type) {
        if (type.isInterface() && instance.proxy != instance.raw && type.isInstance(instance.proxy)) {
            return type.cast(instance.proxy);
        }
        if (!type.isInstance(instance.raw)) {
            throw new ContainerException("Binding " + instance.raw.getClass().getName() + " is not a " + type.getName());
        }
        return type.cast(instance.raw);
    }

    private void ensureOpen() {
        if (closed || closing) {
            throw new ContainerException("Container is closed");
        }
    }

    private record Instance(Object raw, Object proxy) {
    }
}
