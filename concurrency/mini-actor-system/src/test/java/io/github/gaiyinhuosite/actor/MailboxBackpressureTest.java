package io.github.gaiyinhuosite.actor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
class MailboxBackpressureTest {

    @Test
    void dropNewPublishesTheIncomingMessage() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CopyOnWriteArrayList<DeadLetter> letters = new CopyOnWriteArrayList<>();
        try (ActorSystem system = ActorSystem.create("drop-new", 1)) {
            system.subscribeDeadLetters(letters::add);
            ActorRef<Object> ref = busy(system, Mailbox.bounded(1, Backpressure.DROP_NEW), entered, release, true);
            try {
                ref.tell("block");
                Waits.await(entered);
                CompletableFuture<List<Object>> kept = ref.ask(1, Waits.TIMEOUT);
                ref.tell(2);
                assertEquals(1, ref.pendingMessages());
                assertTrue(letters.stream().anyMatch(letter -> Integer.valueOf(2).equals(letter.message())
                        && DeadLetter.DROPPED_NEW.equals(letter.reason())
                        && ref.path().equals(letter.recipient())));
                release.countDown();
                assertEquals(List.of(1), Waits.get(kept));
            } finally {
                release.countDown();
            }
        }
    }

    @Test
    void dropOldestFailsTheEvictedAsk() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CopyOnWriteArrayList<DeadLetter> letters = new CopyOnWriteArrayList<>();
        try (ActorSystem system = ActorSystem.create("drop-old", 1)) {
            system.subscribeDeadLetters(letters::add);
            ActorRef<Object> ref = busy(system, Mailbox.bounded(1, Backpressure.DROP_OLDEST), entered, release, true);
            try {
                ref.tell("block");
                Waits.await(entered);
                CompletableFuture<List<Object>> older = ref.ask("b", Waits.TIMEOUT);
                CompletableFuture<List<Object>> newer = ref.ask("c", Waits.TIMEOUT);
                assertTrue(older.isCompletedExceptionally());
                ExecutionException error = assertThrows(ExecutionException.class, () -> Waits.get(older));
                MailboxFullException full = assertInstanceOf(MailboxFullException.class, error.getCause());
                assertEquals(ref.path(), full.path());
                assertEquals(1, ref.pendingMessages());
                assertTrue(letters.stream().anyMatch(letter -> "b".equals(letter.message())
                        && DeadLetter.DROPPED_OLDEST.equals(letter.reason())));
                release.countDown();
                assertEquals(List.of("c"), Waits.get(newer));
            } finally {
                release.countDown();
            }
        }
    }

    @Test
    void rejectThrowsFromTellAndFailsAskWithoutADeadLetter() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CopyOnWriteArrayList<DeadLetter> letters = new CopyOnWriteArrayList<>();
        try (ActorSystem system = ActorSystem.create("reject", 1)) {
            system.subscribeDeadLetters(letters::add);
            ActorRef<Object> ref = busy(system, Mailbox.bounded(1, Backpressure.REJECT), entered, release, true);
            try {
                ref.tell("block");
                Waits.await(entered);
                CompletableFuture<List<Object>> kept = ref.ask("b", Waits.TIMEOUT);
                MailboxFullException thrown = assertThrows(MailboxFullException.class, () -> ref.tell("c"));
                assertEquals(ref.path(), thrown.path());
                CompletableFuture<Object> refused = ref.ask("d", Waits.TIMEOUT);
                assertTrue(refused.isCompletedExceptionally());
                ExecutionException error = assertThrows(ExecutionException.class, () -> Waits.get(refused));
                assertInstanceOf(MailboxFullException.class, error.getCause());
                assertEquals(1, ref.pendingMessages());
                assertTrue(letters.isEmpty());
                release.countDown();
                assertEquals(List.of("b"), Waits.get(kept));
            } finally {
                release.countDown();
            }
        }
    }

    @Test
    void unboundedMailboxAcceptsABurstWhileTheActorIsBusy() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        try (ActorSystem system = ActorSystem.create("unbounded", 1)) {
            ActorRef<Object> ref = busy(system, Mailbox.unbounded(), entered, release, false);
            try {
                ref.tell("block");
                Waits.await(entered);
                int count = 1_000;
                for (int i = 0; i < count; i++) {
                    ref.tell(i);
                }
                CompletableFuture<Integer> total = ref.ask("count", Waits.TIMEOUT);
                assertEquals(count + 1, ref.pendingMessages());
                release.countDown();
                assertEquals(count, Waits.get(total));
            } finally {
                release.countDown();
            }
        }
    }

    @Test
    void stopIsAcceptedWhenTheMailboxIsFull() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch stopped = new CountDownLatch(1);
        List<Object> seen = new ArrayList<>();
        try (ActorSystem system = ActorSystem.create("stop-full", 1)) {
            ActorRef<Object> ref = system.actorOf(Props.create(() -> new Actor<Object>() {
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
            }).withMailbox(Mailbox.bounded(1, Backpressure.REJECT)), "a");
            try {
                ref.tell("block");
                Waits.await(entered);
                ref.tell(1);
                assertThrows(MailboxFullException.class, () -> ref.tell(2));
                system.stop(ref);
                release.countDown();
                Waits.await(stopped);
                assertEquals(List.of(1), seen);
                assertTrue(ref.isTerminated());
            } finally {
                release.countDown();
            }
        }
    }

    @Test
    void mailboxSpecRejectsNonsense() {
        assertThrows(IllegalArgumentException.class, () -> Mailbox.bounded(0, Backpressure.REJECT));
        assertThrows(NullPointerException.class, () -> Mailbox.bounded(1, null));
        Mailbox unbounded = Mailbox.unbounded();
        assertTrue(unbounded.isUnbounded());
        assertThrows(IllegalStateException.class, unbounded::capacity);
        assertThrows(IllegalStateException.class, unbounded::backpressure);
        Mailbox bounded = Mailbox.bounded(4, Backpressure.DROP_NEW);
        assertEquals(4, bounded.capacity());
        assertEquals(Backpressure.DROP_NEW, bounded.backpressure());
    }

    private static ActorRef<Object> busy(ActorSystem system, Mailbox mailbox, CountDownLatch entered,
            CountDownLatch release, boolean reply) {
        return system.actorOf(Props.create(() -> {
            int[] received = new int[1];
            return (Actor<Object>) (context, message) -> {
                if ("block".equals(message)) {
                    entered.countDown();
                    if (!release.await(5, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("not released");
                    }
                    return;
                }
                if ("count".equals(message)) {
                    context.reply(received[0]);
                    return;
                }
                received[0]++;
                if (reply) {
                    context.reply(List.of(message));
                }
            };
        }).withMailbox(mailbox), "a");
    }
}
