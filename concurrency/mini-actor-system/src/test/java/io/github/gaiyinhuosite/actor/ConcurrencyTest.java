package io.github.gaiyinhuosite.actor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

@Timeout(20)
class ConcurrencyTest {

    private static final Object DUMP = new Object();

    @Test
    void eachProducerKeepsItsOwnOrderAndTheActorDoesNotReenter() throws Exception {
        AtomicInteger violations = new AtomicInteger();
        try (ActorSystem system = ActorSystem.create("ordered", 4)) {
            ActorRef<Object> ref = system.actorOf(() -> new Actor<Object>() {
                private final List<Note> notes = new ArrayList<>();
                private final AtomicInteger depth = new AtomicInteger();

                @Override
                public void onReceive(ActorContext<Object> context, Object message) {
                    if (message == DUMP) {
                        context.reply(List.copyOf(notes));
                        return;
                    }
                    if (message instanceof Note note) {
                        int now = depth.incrementAndGet();
                        if (now != 1) {
                            violations.incrementAndGet();
                        }
                        for (int spin = 0; spin < 32; spin++) {
                            Thread.onSpinWait();
                        }
                        notes.add(note);
                        depth.decrementAndGet();
                    }
                }
            }, "inbox");
            int producers = 8;
            int each = 100;
            ExecutorService pool = newPool(producers);
            try {
                CountDownLatch start = new CountDownLatch(1);
                CountDownLatch done = new CountDownLatch(producers);
                for (int producer = 0; producer < producers; producer++) {
                    int id = producer;
                    pool.execute(() -> {
                        try {
                            start.await();
                            for (int seq = 0; seq < each; seq++) {
                                ref.tell(new Note(id, seq));
                            }
                        } catch (InterruptedException ex) {
                            Thread.currentThread().interrupt();
                        } finally {
                            done.countDown();
                        }
                    });
                }
                start.countDown();
                assertTrue(done.await(5, TimeUnit.SECONDS));
                CompletableFuture<List<Note>> dump = ref.ask(DUMP, Waits.TIMEOUT);
                List<Note> notes = Waits.get(dump);
                assertEquals(producers * each, notes.size());
                int[] next = new int[producers];
                for (Note note : notes) {
                    assertEquals(next[note.producer()], note.seq(), note.toString());
                    next[note.producer()]++;
                }
                assertEquals(0, violations.get());
            } finally {
                pool.shutdownNow();
            }
        }
    }

    @Test
    void concurrentAsksReturnTheirOwnValues() throws Exception {
        try (ActorSystem system = ActorSystem.create("asks", 4)) {
            ActorRef<Integer> ref = system.actorOf(() -> (Actor<Integer>) (context, message) ->
                    context.reply(message), "echo");
            int threads = 4;
            int each = 40;
            ExecutorService pool = newPool(threads);
            try {
                CountDownLatch start = new CountDownLatch(1);
                CountDownLatch done = new CountDownLatch(threads);
                List<List<CompletableFuture<Integer>>> groups = new ArrayList<>();
                for (int thread = 0; thread < threads; thread++) {
                    int base = thread * each;
                    List<CompletableFuture<Integer>> mine = new ArrayList<>();
                    groups.add(mine);
                    pool.execute(() -> {
                        try {
                            start.await();
                            for (int offset = 0; offset < each; offset++) {
                                mine.add(ref.ask(base + offset, Waits.TIMEOUT));
                            }
                        } catch (InterruptedException ex) {
                            Thread.currentThread().interrupt();
                        } finally {
                            done.countDown();
                        }
                    });
                }
                start.countDown();
                assertTrue(done.await(5, TimeUnit.SECONDS));
                for (int thread = 0; thread < threads; thread++) {
                    List<CompletableFuture<Integer>> mine = groups.get(thread);
                    assertEquals(each, mine.size());
                    for (int offset = 0; offset < each; offset++) {
                        assertEquals(thread * each + offset, Waits.get(mine.get(offset)));
                    }
                }
            } finally {
                pool.shutdownNow();
            }
        }
    }

    @Test
    void twoActorsHandleMessagesAtTheSameTime() throws Exception {
        CountDownLatch both = new CountDownLatch(2);
        CountDownLatch release = new CountDownLatch(1);
        try (ActorSystem system = ActorSystem.create("overlap", 2)) {
            Actor<String> actor = (context, message) -> {
                both.countDown();
                if (!release.await(5, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("not released");
                }
            };
            ActorRef<String> left = system.actorOf(() -> actor, "left");
            ActorRef<String> right = system.actorOf(() -> actor, "right");
            try {
                left.tell("go");
                right.tell("go");
                Waits.await(both);
            } finally {
                release.countDown();
            }
        }
    }

    @Test
    void shutdownAccountsForEveryConcurrentTell() throws Exception {
        AtomicInteger handled = new AtomicInteger();
        AtomicInteger letters = new AtomicInteger();
        try (ActorSystem system = ActorSystem.create("drain", 4)) {
            system.subscribeDeadLetters(letter -> letters.incrementAndGet());
            ActorRef<Integer> ref = system.actorOf(() -> (Actor<Integer>) (context, message) ->
                    handled.incrementAndGet(), "inbox");
            int threads = 4;
            int each = 200;
            ExecutorService pool = newPool(threads);
            CountDownLatch start = new CountDownLatch(1);
            CountDownLatch done = new CountDownLatch(threads);
            try {
                for (int thread = 0; thread < threads; thread++) {
                    pool.execute(() -> {
                        try {
                            start.await();
                            for (int i = 0; i < each; i++) {
                                ref.tell(i);
                            }
                        } catch (InterruptedException ex) {
                            Thread.currentThread().interrupt();
                        } finally {
                            done.countDown();
                        }
                    });
                }
                start.countDown();
                system.shutdown();
                assertTrue(done.await(5, TimeUnit.SECONDS));
                assertTrue(system.awaitTermination(Waits.TIMEOUT));
                assertEquals(threads * each, handled.get() + letters.get());
            } finally {
                pool.shutdownNow();
            }
        }
    }

    private static ExecutorService newPool(int threads) {
        return Executors.newFixedThreadPool(threads, runnable -> {
            Thread thread = new Thread(runnable);
            thread.setDaemon(true);
            return thread;
        });
    }

    private record Note(int producer, int seq) {
    }
}
