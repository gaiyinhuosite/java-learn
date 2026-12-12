package io.github.gaiyinhuosite.actor;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

@Timeout(20)
class AskTest {

    @Test
    void askReturnsTheReply() throws Exception {
        try (ActorSystem system = ActorSystem.create("ask", 1)) {
            ActorRef<String> ref = system.actorOf(() -> (Actor<String>) (context, message) ->
                    context.reply(message + "!"), "a");
            CompletableFuture<String> future = ref.ask("ping", Waits.TIMEOUT);
            assertEquals("ping!", Waits.get(future));
        }
    }

    @Test
    void nullReplyIsASuccessfulResult() throws Exception {
        try (ActorSystem system = ActorSystem.create("null-reply", 1)) {
            ActorRef<String> ref = system.actorOf(() -> (Actor<String>) (context, message) ->
                    context.reply(null), "a");
            CompletableFuture<String> future = ref.ask("x", Waits.TIMEOUT);
            assertNull(Waits.get(future));
            assertTrue(future.isDone());
        }
    }

    @Test
    void askTimesOutWhileTheActorIsBlockedAndALateReplyIsADeadLetter() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch late = new CountDownLatch(1);
        try (ActorSystem system = ActorSystem.create("timeout", 1)) {
            system.subscribeDeadLetters(letter -> {
                if (DeadLetter.LATE_REPLY.equals(letter.reason()) && "ping".equals(letter.message())) {
                    late.countDown();
                }
            });
            ActorRef<String> ref = system.actorOf(() -> (Actor<String>) (context, message) -> {
                if ("block".equals(message)) {
                    entered.countDown();
                    if (!release.await(5, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("not released");
                    }
                    return;
                }
                context.reply(message);
            }, "a");
            try {
                ref.tell("block");
                Waits.await(entered);
                CompletableFuture<String> future = ref.ask("ping", Duration.ofMillis(50));
                ExecutionException error = assertThrows(ExecutionException.class,
                        () -> future.get(5, TimeUnit.SECONDS));
                AskTimeoutException timeout = assertInstanceOf(AskTimeoutException.class, error.getCause());
                assertEquals(ref.path(), timeout.path());
                assertEquals(Duration.ofMillis(50), timeout.timeout());
                release.countDown();
                Waits.await(late);
                assertTrue(future.isCompletedExceptionally());
                CompletableFuture<String> again = ref.ask("pong", Waits.TIMEOUT);
                assertEquals("pong", Waits.get(again));
            } finally {
                release.countDown();
            }
        }
    }

    @Test
    void doubleReplyKeepsTheFirstValue() throws Exception {
        CopyOnWriteArrayList<DeadLetter> letters = new CopyOnWriteArrayList<>();
        try (ActorSystem system = ActorSystem.create("twice", 1)) {
            system.subscribeDeadLetters(letters::add);
            ActorRef<String> ref = system.actorOf(() -> (Actor<String>) (context, message) -> {
                context.reply("one");
                context.reply("two");
            }, "a");
            CompletableFuture<String> future = ref.ask("x", Waits.TIMEOUT);
            assertEquals("one", Waits.get(future));
            // The second reply is published after the first complete() wakes this thread, so wait
            // until a later message has been handled before reading the dead-letter log.
            CompletableFuture<String> later = ref.ask("y", Waits.TIMEOUT);
            assertEquals("one", Waits.get(later));
            assertTrue(letters.stream().anyMatch(letter -> "two".equals(letter.message())
                    && DeadLetter.LATE_REPLY.equals(letter.reason())));
        }
    }

    @Test
    void replyFailureCompletesTheAsk() throws Exception {
        try (ActorSystem system = ActorSystem.create("fail", 1)) {
            ActorRef<String> ref = system.actorOf(() -> (Actor<String>) (context, message) ->
                    context.replyFailure(new IllegalArgumentException("no")), "a");
            CompletableFuture<String> future = ref.ask("x", Waits.TIMEOUT);
            ExecutionException error = assertThrows(ExecutionException.class, () -> Waits.get(future));
            IllegalArgumentException cause = assertInstanceOf(IllegalArgumentException.class, error.getCause());
            assertEquals("no", cause.getMessage());
        }
    }

    @Test
    void nonPositiveTimeoutIsRejectedBeforeEnqueue() {
        try (ActorSystem system = ActorSystem.create("bad-timeout", 1)) {
            ActorRef<String> ref = system.actorOf(() -> (Actor<String>) (context, message) ->
                    context.reply(message), "a");
            assertThrows(IllegalArgumentException.class, () -> ref.ask("x", Duration.ZERO));
            assertThrows(IllegalArgumentException.class, () -> ref.ask("x", Duration.ofMillis(-5)));
            assertThrows(NullPointerException.class, () -> ref.ask(null, Waits.TIMEOUT));
            assertThrows(NullPointerException.class, () -> ref.ask("x", null));
            assertEquals(0, ref.pendingMessages());
        }
    }

    @Test
    void sequentialAsksKeepTheirOwnReplies() throws Exception {
        try (ActorSystem system = ActorSystem.create("many", 1)) {
            ActorRef<Integer> ref = system.actorOf(() -> (Actor<Integer>) (context, message) ->
                    context.reply(message), "a");
            int count = 100;
            List<CompletableFuture<Integer>> futures = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                futures.add(ref.ask(i, Waits.TIMEOUT));
            }
            for (int i = 0; i < count; i++) {
                assertEquals(i, Waits.get(futures.get(i)));
            }
        }
    }
}
