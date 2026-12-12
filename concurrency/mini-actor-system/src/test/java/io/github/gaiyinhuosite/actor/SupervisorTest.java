package io.github.gaiyinhuosite.actor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

@Timeout(20)
class SupervisorTest {

    @Test
    void resumeKeepsStateAndSkipsTheFailedMessage() throws Exception {
        List<String> hooks = Collections.synchronizedList(new ArrayList<>());
        AtomicInteger booms = new AtomicInteger();
        try (ActorSystem system = ActorSystem.create("resume", 1)) {
            ActorRef<Object> ref = system.actorOf(
                    Props.create(() -> new Counter(hooks, booms, SupervisorStrategy.RESUME)), "a");
            ref.tell(5);
            ref.tell("boom");
            ref.tell(7);
            CompletableFuture<Integer> value = ref.ask("get", Waits.TIMEOUT);
            assertEquals(7, Waits.get(value));
            assertEquals(1, booms.get());
            assertEquals(List.of("start"), List.copyOf(hooks));
        }
    }

    @Test
    void restartReplacesTheInstanceAndStillHandlesTheNextMessage() throws Exception {
        List<String> hooks = Collections.synchronizedList(new ArrayList<>());
        AtomicInteger booms = new AtomicInteger();
        try (ActorSystem system = ActorSystem.create("restart", 1)) {
            ActorRef<Object> ref = system.actorOf(
                    Props.create(() -> new Counter(hooks, booms, SupervisorStrategy.RESTART)), "a");
            ref.tell(5);
            ref.tell("boom");
            CompletableFuture<Integer> cleared = ref.ask("get", Waits.TIMEOUT);
            assertEquals(0, Waits.get(cleared));
            assertEquals(1, booms.get());
            assertEquals(List.of("start", "stop", "start"), List.copyOf(hooks));
            ref.tell(4);
            CompletableFuture<Integer> again = ref.ask("get", Waits.TIMEOUT);
            assertEquals(4, Waits.get(again));
            system.shutdown();
            assertTrue(system.awaitTermination(Waits.TIMEOUT));
            assertEquals(List.of("start", "stop", "start", "stop"), List.copyOf(hooks));
        }
    }

    @Test
    void stopDropsTheRestOfTheMailbox() throws Exception {
        List<String> hooks = Collections.synchronizedList(new ArrayList<>());
        AtomicInteger booms = new AtomicInteger();
        try (ActorSystem system = ActorSystem.create("halt", 1)) {
            ActorRef<Object> ref = system.actorOf(
                    Props.create(() -> new Counter(hooks, booms, SupervisorStrategy.STOP)), "a");
            ref.tell(5);
            ref.tell("boom");
            CompletableFuture<Integer> value = ref.ask("get", Waits.TIMEOUT);
            ExecutionException error = assertThrows(ExecutionException.class, () -> Waits.get(value));
            assertInstanceOf(ActorTerminatedException.class, error.getCause());
            assertTrue(ref.isTerminated());
            assertEquals(1, booms.get());
            assertEquals(List.of("start", "stop"), List.copyOf(hooks));
        }
    }

    @Test
    void propsStrategyOverridesTheActorMethod() throws Exception {
        List<String> hooks = Collections.synchronizedList(new ArrayList<>());
        AtomicInteger booms = new AtomicInteger();
        try (ActorSystem system = ActorSystem.create("override", 1)) {
            Props<Object> resume = Props.create(() -> new Counter(hooks, booms, SupervisorStrategy.STOP))
                    .withSupervisor(SupervisorStrategy.RESUME);
            ActorRef<Object> ref = system.actorOf(resume, "a");
            ref.tell(5);
            ref.tell("boom");
            CompletableFuture<Integer> value = ref.ask("get", Waits.TIMEOUT);
            assertEquals(5, Waits.get(value));
            assertEquals(List.of("start"), List.copyOf(hooks));

            Props<Object> original = Props.create(() -> new Counter(hooks, booms, SupervisorStrategy.RESUME));
            assertTrue(original.supervisor().isEmpty());
            assertEquals(SupervisorStrategy.STOP, original.withSupervisor(SupervisorStrategy.STOP).supervisor().orElseThrow());
        }
    }

    @Test
    void failedRestartPreStartStopsWithoutASecondPostStop() throws Exception {
        AtomicInteger created = new AtomicInteger();
        AtomicInteger posts = new AtomicInteger();
        try (ActorSystem system = ActorSystem.create("restart-fail", 1)) {
            ActorRef<String> ref = system.actorOf(Props.create(() -> {
                int id = created.incrementAndGet();
                return new Actor<String>() {
                    @Override
                    public void preStart(ActorContext<String> context) {
                        if (id > 1) {
                            throw new IllegalStateException("preStart");
                        }
                    }

                    @Override
                    public void onReceive(ActorContext<String> context, String message) {
                        throw new IllegalStateException("boom");
                    }

                    @Override
                    public void postStop(ActorContext<String> context) {
                        posts.incrementAndGet();
                    }
                };
            }), "a");
            ref.tell("x");
            CompletableFuture<String> follow = ref.ask("y", Waits.TIMEOUT);
            ExecutionException error = assertThrows(ExecutionException.class, () -> Waits.get(follow));
            assertInstanceOf(ActorTerminatedException.class, error.getCause());
            assertEquals(2, created.get());
            assertEquals(1, posts.get());
            assertTrue(ref.isTerminated());
        }
    }

    @Test
    void postStopFailureStillTerminatesTheSystem() throws Exception {
        AtomicInteger seen = new AtomicInteger();
        AtomicInteger posts = new AtomicInteger();
        try (ActorSystem system = ActorSystem.create("post-fail", 1)) {
            ActorRef<String> ref = system.actorOf(() -> new Actor<String>() {
                @Override
                public void onReceive(ActorContext<String> context, String message) {
                    seen.incrementAndGet();
                }

                @Override
                public void postStop(ActorContext<String> context) {
                    posts.incrementAndGet();
                    throw new IllegalStateException("post");
                }
            }, "a");
            ref.tell("x");
            system.shutdown();
            assertTrue(system.awaitTermination(Waits.TIMEOUT));
            assertEquals(1, seen.get());
            assertEquals(1, posts.get());
            assertTrue(ref.isTerminated());
        }
    }

    private static final class Counter implements Actor<Object> {

        private final List<String> hooks;
        private final AtomicInteger booms;
        private final SupervisorStrategy strategy;
        private int value;

        private Counter(List<String> hooks, AtomicInteger booms, SupervisorStrategy strategy) {
            this.hooks = hooks;
            this.booms = booms;
            this.strategy = strategy;
        }

        @Override
        public void preStart(ActorContext<Object> context) {
            hooks.add("start");
        }

        @Override
        public void postStop(ActorContext<Object> context) {
            hooks.add("stop");
        }

        @Override
        public SupervisorStrategy supervisorStrategy() {
            return strategy;
        }

        @Override
        public void onReceive(ActorContext<Object> context, Object message) {
            if (message instanceof Integer number) {
                value = number;
                return;
            }
            if ("boom".equals(message)) {
                booms.incrementAndGet();
                throw new IllegalStateException("boom");
            }
            if ("get".equals(message)) {
                context.reply(value);
            }
        }
    }
}
