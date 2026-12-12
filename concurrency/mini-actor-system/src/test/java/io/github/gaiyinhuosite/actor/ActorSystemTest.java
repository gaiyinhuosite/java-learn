package io.github.gaiyinhuosite.actor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

@Timeout(20)
class ActorSystemTest {

    private static final Object DUMP = new Object();

    @Test
    void preStartRunsOnTheCallerAndSelfTellsAreQueuedInOrder() throws Exception {
        AtomicReference<String> preStartThread = new AtomicReference<>();
        List<Object> seen = new ArrayList<>();
        try (ActorSystem system = ActorSystem.create("boot", 1)) {
            ActorRef<Object> ref = system.actorOf(() -> new Actor<Object>() {
                @Override
                public void preStart(ActorContext<Object> context) {
                    preStartThread.set(Thread.currentThread().getName());
                    context.self().tell(1);
                    context.self().tell(2);
                }

                @Override
                public void onReceive(ActorContext<Object> context, Object message) {
                    if (message == DUMP) {
                        context.reply(List.copyOf(seen));
                        return;
                    }
                    seen.add(message);
                }
            }, "a");
            assertEquals(Thread.currentThread().getName(), preStartThread.get());
            CompletableFuture<List<Object>> dump = ref.ask(DUMP, Waits.TIMEOUT);
            assertEquals(List.of(1, 2), Waits.get(dump));
            assertEquals("/boot/a", ref.path());
            assertEquals("a", ref.name());
            assertFalse(ref.isTerminated());
            assertEquals(0, ref.pendingMessages());
        }
    }

    @Test
    void fastTellsFromOneThreadStayInOrder() throws Exception {
        try (ActorSystem system = ActorSystem.create("order", 1)) {
            ActorRef<Object> ref = system.actorOf(() -> recorder(), "inbox");
            int count = 500;
            for (int i = 0; i < count; i++) {
                ref.tell(i);
            }
            CompletableFuture<List<Object>> dump = ref.ask(DUMP, Waits.TIMEOUT);
            assertEquals(range(count), Waits.get(dump));
        }
    }

    @Test
    void queuedTellsStayInOrderWhileTheActorIsBusy() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        try (ActorSystem system = ActorSystem.create("busy-order", 1)) {
            ActorRef<Object> ref = system.actorOf(() -> blockedRecorder(entered, release), "inbox");
            try {
                ref.tell("block");
                Waits.await(entered);
                for (int i = 0; i < 100; i++) {
                    ref.tell(i);
                }
                assertEquals(100, ref.pendingMessages());
                CompletableFuture<List<Object>> dump = ref.ask(DUMP, Waits.TIMEOUT);
                release.countDown();
                assertEquals(range(100), Waits.get(dump));
            } finally {
                release.countDown();
            }
        }
    }

    @Test
    void selfTellsAreHandledAfterTheMessageThatSentThem() throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        List<Integer> seen = new ArrayList<>();
        try (ActorSystem system = ActorSystem.create("self", 1)) {
            ActorRef<Object> ref = system.actorOf(() -> (Actor<Object>) (context, message) -> {
                if ("fan".equals(message)) {
                    context.self().tell(1);
                    context.self().tell(2);
                    context.self().tell(3);
                    return;
                }
                if (message instanceof Integer number) {
                    seen.add(number);
                    if (number == 3) {
                        done.countDown();
                    }
                }
            }, "a");
            ref.tell("fan");
            Waits.await(done);
            assertEquals(List.of(1, 2, 3), seen);
        }
    }

    @Test
    void stopProcessesWhatWasAlreadyQueued() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch stopped = new CountDownLatch(1);
        List<Object> seen = new ArrayList<>();
        try (ActorSystem system = ActorSystem.create("stop", 1)) {
            ActorRef<Object> ref = system.actorOf(() -> new Actor<Object>() {
                @Override
                public void onReceive(ActorContext<Object> context, Object message) throws Exception {
                    if ("block".equals(message)) {
                        entered.countDown();
                        if (!release.await(5, TimeUnit.SECONDS)) {
                            throw new IllegalStateException("not released");
                        }
                        return;
                    }
                    seen.add(message);
                }

                @Override
                public void postStop(ActorContext<Object> context) {
                    stopped.countDown();
                }
            }, "a");
            try {
                ref.tell("block");
                Waits.await(entered);
                ref.tell(2);
                ref.tell(3);
                system.stop(ref);
                assertFalse(ref.isTerminated());
                release.countDown();
                Waits.await(stopped);
                assertEquals(List.of(2, 3), seen);
                assertTrue(ref.isTerminated());
                assertEquals(0, ref.pendingMessages());
            } finally {
                release.countDown();
            }
        }
    }

    @Test
    void tellAfterStopIsADeadLetter() throws Exception {
        CountDownLatch stopped = new CountDownLatch(1);
        CopyOnWriteArrayList<DeadLetter> letters = new CopyOnWriteArrayList<>();
        try (ActorSystem system = ActorSystem.create("dead", 1)) {
            system.subscribeDeadLetters(letters::add);
            ActorRef<String> ref = system.actorOf(() -> new Actor<String>() {
                @Override
                public void onReceive(ActorContext<String> context, String message) {
                    context.stop();
                }

                @Override
                public void postStop(ActorContext<String> context) {
                    stopped.countDown();
                }
            }, "a");
            ref.tell("stop");
            Waits.await(stopped);
            ref.tell("late");
            assertEquals(1, letters.size());
            DeadLetter letter = letters.get(0);
            assertEquals("late", letter.message());
            assertEquals(DeadLetter.TERMINATED, letter.reason());
            assertEquals("/dead/a", letter.recipient());
            assertEquals("noSender", letter.sender());
            ExecutionException error = assertThrows(ExecutionException.class,
                    () -> Waits.get(ref.ask("again", Waits.TIMEOUT)));
            assertInstanceOf(ActorTerminatedException.class, error.getCause());
            assertTrue(letters.stream().anyMatch(item -> "again".equals(item.message())));
        }
    }

    @Test
    void shutdownDrainsQueuedMessagesThenRejectsNewActors() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch stopped = new CountDownLatch(1);
        List<Integer> seen = new ArrayList<>();
        try (ActorSystem system = ActorSystem.create("down", 1)) {
            ActorRef<Object> ref = system.actorOf(() -> new Actor<Object>() {
                @Override
                public void onReceive(ActorContext<Object> context, Object message) throws Exception {
                    if ("block".equals(message)) {
                        entered.countDown();
                        if (!release.await(5, TimeUnit.SECONDS)) {
                            throw new IllegalStateException("not released");
                        }
                        return;
                    }
                    seen.add((Integer) message);
                }

                @Override
                public void postStop(ActorContext<Object> context) {
                    stopped.countDown();
                }
            }, "a");
            try {
                ref.tell("block");
                Waits.await(entered);
                ref.tell(1);
                ref.tell(2);
                system.shutdown();
                assertEquals(1, stopped.getCount());
                assertThrows(IllegalStateException.class, () -> system.actorOf(() -> recorder(), "b"));
                release.countDown();
                assertTrue(system.awaitTermination(Waits.TIMEOUT));
                assertTrue(system.isTerminated());
                Waits.await(stopped);
                assertEquals(List.of(1, 2), seen);
                system.shutdown();
                assertTrue(system.awaitTermination(Duration.ZERO));
            } finally {
                release.countDown();
            }
        }
    }

    @Test
    void emptySystemTerminatesAndAwaitBeforeShutdownFails() throws Exception {
        ActorSystem system = ActorSystem.create("empty", 1);
        try {
            assertThrows(IllegalStateException.class, () -> system.awaitTermination(Duration.ofMillis(1)));
            system.shutdown();
            assertTrue(system.awaitTermination(Waits.TIMEOUT));
            assertTrue(system.isTerminated());
        } finally {
            system.close();
        }
        ActorSystem closed = ActorSystem.create("closed", 1);
        closed.close();
        closed.close();
        assertTrue(closed.isTerminated());
    }

    @Test
    void awaitTerminationOnAnActorThreadFailsTheAsk() throws Exception {
        try (ActorSystem system = ActorSystem.create("reenter", 1)) {
            ActorRef<String> ref = system.actorOf(() -> (Actor<String>) (context, message) ->
                    context.system().awaitTermination(Duration.ofMillis(10)), "a");
            CompletableFuture<String> future = ref.ask("x", Waits.TIMEOUT);
            ExecutionException error = assertThrows(ExecutionException.class, () -> Waits.get(future));
            IllegalStateException cause = assertInstanceOf(IllegalStateException.class, error.getCause());
            assertTrue(cause.getMessage().contains("awaitTermination"));
        }
    }

    @Test
    void deadLetterListenersAreIsolatedAndCanUnsubscribe() {
        try (ActorSystem system = ActorSystem.create("listeners", 1)) {
            AtomicInteger first = new AtomicInteger();
            AtomicInteger second = new AtomicInteger();
            system.subscribeDeadLetters(letter -> {
                first.incrementAndGet();
                throw new IllegalStateException("listener failed");
            });
            Consumer<DeadLetter> other = letter -> second.incrementAndGet();
            system.subscribeDeadLetters(other);
            system.deadLetters().tell("one");
            system.unsubscribeDeadLetters(other);
            system.deadLetters().tell("two");
            assertEquals(2, first.get());
            assertEquals(1, second.get());
            CompletableFuture<Object> ask = system.deadLetters().ask("three", Waits.TIMEOUT);
            ExecutionException error = assertThrows(ExecutionException.class, () -> Waits.get(ask));
            assertInstanceOf(ActorTerminatedException.class, error.getCause());
            assertEquals(3, first.get());
        }
    }

    @Test
    void rejectsBadNamesDuplicatesAndForeignRefs() {
        assertThrows(NullPointerException.class, () -> ActorSystem.create(null));
        assertThrows(IllegalArgumentException.class, () -> ActorSystem.create(" "));
        assertThrows(IllegalArgumentException.class, () -> ActorSystem.create("a/b"));
        assertThrows(IllegalArgumentException.class, () -> ActorSystem.create("ok", 0));
        assertThrows(NullPointerException.class, () -> Props.create(null));
        try (ActorSystem system = ActorSystem.create("names", 1);
                ActorSystem other = ActorSystem.create("other", 1)) {
            ActorRef<String> ref = system.actorOf(() -> (Actor<String>) (context, message) -> {
            }, "a");
            assertThrows(IllegalArgumentException.class, () -> system.actorOf(() -> (Actor<String>) (c, m) -> {
            }, "a"));
            assertThrows(IllegalArgumentException.class, () -> system.actorOf(() -> (Actor<String>) (c, m) -> {
            }, "a/b"));
            assertThrows(NullPointerException.class, () -> ref.tell(null));
            assertThrows(IllegalArgumentException.class, () -> system.stop(ActorRef.noSender()));
            assertThrows(IllegalArgumentException.class, () -> system.stop(system.deadLetters()));
            assertThrows(IllegalArgumentException.class, () -> system.stop(other.actorOf(() -> (Actor<String>) (c, m) -> {
            }, "b")));
            assertThrows(UnsupportedOperationException.class, () -> ActorRef.noSender().tell("x"));
        }
    }

    @Test
    void failedPreStartDoesNotCallPostStopAndReleasesTheName() {
        AtomicInteger posts = new AtomicInteger();
        try (ActorSystem system = ActorSystem.create("init", 1)) {
            ActorInitializationException error = assertThrows(ActorInitializationException.class,
                    () -> system.actorOf(() -> new Actor<String>() {
                        @Override
                        public void preStart(ActorContext<String> context) {
                            throw new IllegalStateException("nope");
                        }

                        @Override
                        public void onReceive(ActorContext<String> context, String message) {
                        }

                        @Override
                        public void postStop(ActorContext<String> context) {
                            posts.incrementAndGet();
                        }
                    }, "a"));
            assertEquals("nope", error.getCause().getMessage());
            assertEquals("/init/a", error.path());
            assertEquals(0, posts.get());
            ActorRef<String> replaced = system.actorOf(() -> (Actor<String>) (context, message) -> {
            }, "a");
            assertEquals("/init/a", replaced.path());
        }
    }

    @Test
    void nullFactoryIsAnInitializationFailure() {
        try (ActorSystem system = ActorSystem.create("null-factory", 1)) {
            ActorInitializationException error = assertThrows(ActorInitializationException.class,
                    () -> system.actorOf(Props.create(() -> (Actor<String>) null), "a"));
            assertNull(error.getCause());
            assertTrue(error.getMessage().contains("null"));
        }
    }

    @Test
    void preStartCanStopTheActor() throws Exception {
        CountDownLatch stopped = new CountDownLatch(1);
        try (ActorSystem system = ActorSystem.create("pre-stop", 1)) {
            ActorRef<String> ref = system.actorOf(() -> new Actor<String>() {
                @Override
                public void preStart(ActorContext<String> context) {
                    context.stop();
                }

                @Override
                public void onReceive(ActorContext<String> context, String message) {
                    throw new IllegalStateException("should not run");
                }

                @Override
                public void postStop(ActorContext<String> context) {
                    stopped.countDown();
                }
            }, "a");
            Waits.await(stopped);
            assertTrue(ref.isTerminated());
        }
    }

    @Test
    void tellFromPostStopIsADeadLetter() throws Exception {
        CountDownLatch letter = new CountDownLatch(1);
        try (ActorSystem system = ActorSystem.create("post", 1)) {
            system.subscribeDeadLetters(item -> {
                if ("after".equals(item.message()) && DeadLetter.TERMINATED.equals(item.reason())) {
                    letter.countDown();
                }
            });
            ActorRef<String> ref = system.actorOf(() -> new Actor<String>() {
                @Override
                public void onReceive(ActorContext<String> context, String message) {
                    context.stop();
                }

                @Override
                public void postStop(ActorContext<String> context) {
                    context.self().tell("after");
                }
            }, "a");
            ref.tell("go");
            Waits.await(letter);
        }
    }

    @Test
    void tellRecordsTheSenderAndAReplyWithoutAnAskIsADeadLetter() throws Exception {
        CopyOnWriteArrayList<DeadLetter> letters = new CopyOnWriteArrayList<>();
        try (ActorSystem system = ActorSystem.create("sender", 1)) {
            system.subscribeDeadLetters(letters::add);
            ActorRef<String> alice = system.actorOf(() -> (Actor<String>) (context, message) -> {
            }, "alice");
            ActorRef<Object> bob = system.actorOf(() -> (Actor<Object>) (context, message) ->
                    context.reply(context.sender().path()), "bob");
            bob.tell("hello", alice);
            CompletableFuture<String> path = bob.ask("path", Waits.TIMEOUT);
            assertEquals("noSender", Waits.get(path));
            assertTrue(letters.stream().anyMatch(item -> DeadLetter.NO_ASK.equals(item.reason())
                    && "/sender/alice".equals(item.message())));
        }
    }

    private static Actor<Object> recorder() {
        return blockedRecorder(new CountDownLatch(0), new CountDownLatch(0));
    }

    private static Actor<Object> blockedRecorder(CountDownLatch entered, CountDownLatch release) {
        List<Object> seen = new ArrayList<>();
        return (context, message) -> {
            if ("block".equals(message)) {
                entered.countDown();
                if (!release.await(5, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("not released");
                }
                return;
            }
            if (message == DUMP) {
                context.reply(List.copyOf(seen));
                return;
            }
            seen.add(message);
        };
    }

    private static List<Object> range(int count) {
        List<Object> values = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            values.add(i);
        }
        return values;
    }
}
