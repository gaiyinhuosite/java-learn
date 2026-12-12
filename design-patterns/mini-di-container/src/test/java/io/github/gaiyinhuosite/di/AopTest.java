package io.github.gaiyinhuosite.di;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.gaiyinhuosite.di.annotation.Inject;
import io.github.gaiyinhuosite.di.annotation.Intercepted;
import io.github.gaiyinhuosite.di.annotation.Timed;
import io.github.gaiyinhuosite.di.aop.MethodInterceptor;
import io.github.gaiyinhuosite.di.aop.MethodInvocation;
import io.github.gaiyinhuosite.di.aop.TimingInterceptor;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class AopTest {

    @Test
    void interceptorChainWrapsTheTargetAndTimingIsInnermost() throws Exception {
        List<String> events = new ArrayList<>();
        Method run = WorkerImpl.class.getDeclaredMethod("run", String.class);
        try (MiniContainer container = new MiniContainer()) {
            container.instance(EventLog.class, new EventLog(events));
            container.instance(Outer.class, new Outer(events, container.timings(), run));
            container.instance(Inner.class, new Inner(events));
            container.register(WorkerImpl.class);

            Worker worker = container.get(Worker.class);
            assertEquals("AB", worker.run("ab"));
            assertEquals(List.of(
                    "outer-before:0",
                    "inner-before",
                    "target",
                    "inner-after",
                    "outer-after:1"), events);
            assertEquals(1L, container.timings().invocations(run));
            assertTrue(container.timings().totalNanos(run) >= 0L);

            events.clear();
            assertEquals("CD", worker.run("cd"));
            assertEquals(2L, container.timings().invocations(run));
            assertTrue(container.timings().totalNanos(run) >= 0L);
            assertEquals("outer-before:1", events.get(0));
            assertEquals("outer-after:2", events.get(events.size() - 1));
        }
    }

    @Test
    void timingRecordsCallsThatThrow() throws Exception {
        List<String> events = new ArrayList<>();
        Method run = WorkerImpl.class.getDeclaredMethod("run", String.class);
        try (MiniContainer container = new MiniContainer()) {
            wire(container, events);
            Worker worker = container.get(Worker.class);

            IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> worker.run("boom"));

            assertEquals("boom", ex.getMessage());
            assertEquals(1L, container.timings().invocations(run));
            assertTrue(container.timings().totalNanos(run) >= 0L);
            assertEquals(List.of(
                    "outer-before:0",
                    "inner-before",
                    "target",
                    "inner-after",
                    "outer-after:1"), events);
        }
    }

    @Test
    void unannotatedMethodsSkipTheChain() throws Exception {
        List<String> events = new ArrayList<>();
        Method ping = WorkerImpl.class.getDeclaredMethod("ping");
        try (MiniContainer container = new MiniContainer()) {
            wire(container, events);
            Worker worker = container.get(Worker.class);

            assertEquals("pong", worker.ping());

            assertTrue(events.isEmpty());
            assertEquals(0L, container.timings().invocations(ping));
        }
    }

    @Test
    void interfaceGetIsProxiedAndConcreteGetIsTheSameTarget() throws Exception {
        List<String> events = new ArrayList<>();
        Method run = WorkerImpl.class.getDeclaredMethod("run", String.class);
        try (MiniContainer container = new MiniContainer()) {
            wire(container, events);
            Worker proxied = container.get(Worker.class);
            WorkerImpl raw = container.get(WorkerImpl.class);

            assertTrue(Proxy.isProxyClass(proxied.getClass()));
            assertFalse(Proxy.isProxyClass(raw.getClass()));
            assertSame(proxied, container.get(Worker.class));
            assertSame(raw, container.get(WorkerImpl.class));
            assertNotSame(proxied, raw);

            assertEquals("AB", proxied.run("ab"));
            assertEquals(1L, container.timings().invocations(run));
            assertEquals("AB", raw.run("ab"));
            assertEquals(1L, container.timings().invocations(run));
        }
    }

    @Test
    void globalInterceptorRunsOutsideMethodInterceptors() {
        List<String> events = new ArrayList<>();
        try (MiniContainer container = new MiniContainer()) {
            container.addInterceptor(new NamedInterceptor(events, "global"));
            container.instance(EventLog.class, new EventLog(events));
            container.instance(Outer.class, new Outer(events, container.timings(), noop()));
            container.register(GreeterImpl.class);

            assertEquals("hi", container.get(Greeter.class).hello());
            assertEquals(List.of(
                    "global-before",
                    "outer-before:0",
                    "target",
                    "outer-after:0",
                    "global-after"), events);
        }
    }

    @Test
    void timedAnnotationOnTheInterfaceIsRecorded() throws Exception {
        try (MiniContainer container = new MiniContainer()) {
            container.register(ClockedImpl.class);
            Clocked clocked = container.get(Clocked.class);

            assertEquals("now", clocked.now());
            assertTrue(Proxy.isProxyClass(clocked.getClass()));
            Method now = ClockedImpl.class.getDeclaredMethod("now");
            assertEquals(1L, container.timings().invocations(now));
            assertEquals(1, container.timings().snapshot().size());
        }
    }

    @Test
    void timedClassWithoutAPublicInterfaceIsRejected() {
        MiniContainer container = new MiniContainer();
        container.register(Lonely.class);

        ContainerException ex = assertThrows(ContainerException.class, () -> container.get(Lonely.class));
        assertTrue(ex.getMessage().contains("public interface"));
    }

    private static void wire(MiniContainer container, List<String> events) throws Exception {
        Method run = WorkerImpl.class.getDeclaredMethod("run", String.class);
        container.instance(EventLog.class, new EventLog(events));
        container.instance(Outer.class, new Outer(events, container.timings(), run));
        container.instance(Inner.class, new Inner(events));
        container.register(WorkerImpl.class);
    }

    private static Method noop() {
        try {
            return GreeterImpl.class.getDeclaredMethod("hello");
        } catch (NoSuchMethodException ex) {
            throw new IllegalStateException(ex);
        }
    }

    public interface Worker {
        String run(String input);

        String ping();
    }

    public interface Greeter {
        String hello();
    }

    public interface Clocked {
        @Timed
        String now();
    }

    static final class EventLog {
        final List<String> events;

        EventLog(List<String> events) {
            this.events = events;
        }
    }

    static final class WorkerImpl implements Worker {
        final List<String> events;

        @Inject
        WorkerImpl(EventLog log) {
            this.events = log.events;
        }

        @Override
        @Intercepted({Outer.class, Inner.class})
        @Timed
        public String run(String input) {
            events.add("target");
            if ("boom".equals(input)) {
                throw new IllegalArgumentException("boom");
            }
            return input.toUpperCase();
        }

        @Override
        public String ping() {
            return "pong";
        }
    }

    static final class GreeterImpl implements Greeter {
        final List<String> events;

        @Inject
        GreeterImpl(EventLog log) {
            this.events = log.events;
        }

        @Override
        @Intercepted(Outer.class)
        public String hello() {
            events.add("target");
            return "hi";
        }
    }

    static final class ClockedImpl implements Clocked {
        @Override
        public String now() {
            return "now";
        }
    }

    static final class Lonely {
        @Timed
        public String go() {
            return "x";
        }
    }

    static class NamedInterceptor implements MethodInterceptor {
        final List<String> events;
        final String name;

        NamedInterceptor(List<String> events, String name) {
            this.events = events;
            this.name = name;
        }

        @Override
        public Object intercept(MethodInvocation invocation) throws Throwable {
            events.add(name + "-before");
            try {
                return invocation.proceed();
            } finally {
                events.add(name + "-after");
            }
        }
    }

    static final class Outer extends NamedInterceptor {
        final TimingInterceptor timing;
        final Method watched;

        Outer(List<String> events, TimingInterceptor timing, Method watched) {
            super(events, "outer");
            this.timing = timing;
            this.watched = watched;
        }

        @Override
        public Object intercept(MethodInvocation invocation) throws Throwable {
            events.add(name + "-before:" + timing.invocations(watched));
            try {
                return invocation.proceed();
            } finally {
                events.add(name + "-after:" + timing.invocations(watched));
            }
        }
    }

    static final class Inner extends NamedInterceptor {
        Inner(List<String> events) {
            super(events, "inner");
        }
    }
}
