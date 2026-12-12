package io.github.gaiyinhuosite.di.aop;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

/**
 * Counts calls and accumulates nanoseconds per implementation method. Safe to use from several
 * threads. A clock step backwards is recorded as zero so the total does not go negative.
 */
public final class TimingInterceptor implements MethodInterceptor {

    private final ConcurrentHashMap<String, Stats> recorded = new ConcurrentHashMap<>();

    @Override
    public Object intercept(MethodInvocation invocation) throws Throwable {
        long start = System.nanoTime();
        try {
            return invocation.proceed();
        } finally {
            long elapsed = System.nanoTime() - start;
            Stats stats = recorded.computeIfAbsent(methodKey(invocation.method()), ignored -> new Stats());
            stats.invocations.increment();
            stats.totalNanos.add(Math.max(0L, elapsed));
        }
    }

    public long invocations(Method method) {
        Stats stats = recorded.get(methodKey(Objects.requireNonNull(method, "method")));
        return stats == null ? 0L : stats.invocations.sum();
    }

    public long totalNanos(Method method) {
        Stats stats = recorded.get(methodKey(Objects.requireNonNull(method, "method")));
        return stats == null ? 0L : stats.totalNanos.sum();
    }

    /** Snapshot sorted by {@link #methodKey(Method)}. */
    public List<MethodTiming> snapshot() {
        return recorded.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(entry -> new MethodTiming(
                        entry.getKey(),
                        entry.getValue().invocations.sum(),
                        entry.getValue().totalNanos.sum()))
                .toList();
    }

    public static String methodKey(Method method) {
        Objects.requireNonNull(method, "method");
        StringBuilder key = new StringBuilder();
        key.append(method.getDeclaringClass().getSimpleName());
        key.append('#');
        key.append(method.getName());
        key.append('(');
        Class<?>[] parameters = method.getParameterTypes();
        for (int i = 0; i < parameters.length; i++) {
            if (i > 0) {
                key.append(',');
            }
            key.append(parameters[i].getSimpleName());
        }
        key.append(')');
        return key.toString();
    }

    private static final class Stats {
        private final LongAdder invocations = new LongAdder();
        private final LongAdder totalNanos = new LongAdder();
    }
}
