package io.github.gaiyinhuosite.queue.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.gaiyinhuosite.queue.domain.AttemptSnapshot;
import io.github.gaiyinhuosite.queue.domain.NewTask;
import io.github.gaiyinhuosite.queue.domain.QueueStats;
import io.github.gaiyinhuosite.queue.domain.SubmitResult;
import io.github.gaiyinhuosite.queue.domain.TaskSnapshot;
import io.github.gaiyinhuosite.queue.domain.TaskStatus;
import io.github.gaiyinhuosite.queue.error.ApiException;
import io.github.gaiyinhuosite.queue.error.ErrorCode;
import io.github.gaiyinhuosite.queue.handler.EchoHandler;
import io.github.gaiyinhuosite.queue.handler.FailNTimesHandler;
import io.github.gaiyinhuosite.queue.handler.TaskExecution;
import io.github.gaiyinhuosite.queue.handler.TaskHandler;
import io.github.gaiyinhuosite.queue.handler.TaskHandlerRegistry;
import io.github.gaiyinhuosite.queue.handler.WebhookSimHandler;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

@Timeout(20)
class TaskQueueEngineTest {

    private TaskQueueEngine engine;

    @BeforeEach
    void setUp() {
        engine = engine(new QueueSettings(4, 10, 80), new EchoHandler(), new WebhookSimHandler(), new FailNTimesHandler());
        engine.start();
    }

    @AfterEach
    void tearDown() {
        if (engine != null) {
            engine.close();
        }
    }

    @Test
    void echoRunsAndRecordsTheResult() {
        SubmitResult submitted = engine.submit(task("echo", objectMap("message", "hello"), 2, 0, null));
        assertTrue(submitted.created());
        TaskSnapshot done = awaitStatus(engine, submitted.task().id(), TaskStatus.SUCCEEDED);
        assertEquals(1, done.attemptCount());
        assertEquals("hello", nested(done.result(), "echo", "message"));
        assertEquals(1, done.result().get("attempt"));
        assertEquals(1, done.attempts().size());
    }

    @Test
    void idempotencyKeyReturnsTheOriginalTask() {
        NewTask request = task("echo", objectMap("message", "same", "n", 1), 1, 0, "key-1");
        SubmitResult first = engine.submit(request);
        SubmitResult replay = engine.submit(task("echo", objectMap("n", 1, "message", "same"), 1, 0, "key-1"));
        assertTrue(first.created());
        assertFalse(replay.created());
        assertEquals(first.task().id(), replay.task().id());

        ApiException conflict = assertThrows(ApiException.class, () -> engine.submit(
                task("echo", objectMap("message", "other"), 1, 0, "key-1")));
        assertEquals(ErrorCode.CONFLICT, conflict.code());
        assertEquals(1, engine.list(null, "echo").size());
    }

    @Test
    void retriesWithExponentialBackoffAndSucceedsOnAttemptThree() {
        SubmitResult submitted = engine.submit(task("fail-n-times", objectMap("failTimes", 2), 3, 0, null));
        TaskSnapshot done = awaitStatus(engine, submitted.task().id(), TaskStatus.SUCCEEDED);
        assertEquals(3, done.attemptCount());
        assertEquals(3, done.result().get("succeededOnExecution"));
        assertEquals(3, done.attempts().size());
        assertEquals("simulated failure 1 of 2", done.attempts().get(0).error());
        assertEquals(10L, done.attempts().get(0).nextDelayMs());
        assertEquals("simulated failure 2 of 2", done.attempts().get(1).error());
        assertEquals(20L, done.attempts().get(1).nextDelayMs());
        assertEquals(null, done.attempts().get(2).error());
        assertEquals(null, done.attempts().get(2).nextDelayMs());
        long firstGap = Duration.between(done.attempts().get(0).finishedAt(), done.attempts().get(1).startedAt()).toMillis();
        long secondGap = Duration.between(done.attempts().get(1).finishedAt(), done.attempts().get(2).startedAt()).toMillis();
        assertTrue(firstGap >= 8, "first backoff gap " + firstGap);
        assertTrue(secondGap >= 15, "second backoff gap " + secondGap);
    }

    @Test
    void backoffIsCappedAtMaxDelay() {
        try (TaskQueueEngine capped = engine(new QueueSettings(2, 10, 15), new FailNTimesHandler())) {
            capped.start();
            TaskSnapshot done = awaitStatus(
                    capped,
                    capped.submit(task("fail-n-times", objectMap("failTimes", 2), 3, 0, null)).task().id(),
                    TaskStatus.SUCCEEDED);
            assertEquals(10L, done.attempts().get(0).nextDelayMs());
            assertEquals(15L, done.attempts().get(1).nextDelayMs());
        }
    }

    @Test
    void exhaustedRetriesMoveToTheDeadLetterQueueAndCanBeRequeued() {
        SubmitResult submitted = engine.submit(task("fail-n-times", objectMap("failTimes", 3), 3, 0, "dlq-1"));
        String id = submitted.task().id();
        TaskSnapshot dead = awaitStatus(engine, id, TaskStatus.DEAD_LETTER);
        assertEquals(3, dead.attemptCount());
        assertEquals("simulated failure 3 of 3", dead.lastError());
        assertEquals(null, dead.result());
        assertEquals(List.of(id), engine.list(TaskStatus.DEAD_LETTER, null).stream().map(TaskSnapshot::id).toList());

        TaskSnapshot requeued = engine.requeue(id);
        assertTrue(requeued.status() == TaskStatus.PENDING
                || requeued.status() == TaskStatus.RUNNING
                || requeued.status() == TaskStatus.SUCCEEDED);
        TaskSnapshot done = awaitStatus(engine, id, TaskStatus.SUCCEEDED);
        assertEquals(1, done.attemptCount());
        assertEquals(4, done.result().get("succeededOnExecution"));
        assertEquals(4, done.attempts().size());
        assertTrue(engine.list(TaskStatus.DEAD_LETTER, "fail-n-times").isEmpty());

        ApiException again = assertThrows(ApiException.class, () -> engine.requeue(id));
        assertEquals(ErrorCode.CONFLICT, again.code());
    }

    @Test
    void singleAttemptFailureIsDeadLetteredWithoutARetryDelay() {
        TaskSnapshot dead = awaitStatus(
                engine,
                engine.submit(task("fail-n-times", objectMap("failTimes", 1), 1, 0, null)).task().id(),
                TaskStatus.DEAD_LETTER);
        assertEquals(1, dead.attemptCount());
        assertEquals(null, dead.attempts().get(0).nextDelayMs());
    }

    @Test
    void cancelsADelayedTaskBeforeItRuns() throws InterruptedException {
        String id = engine.submit(task("echo", objectMap("message", "later"), 1, 30_000, null)).task().id();
        TaskSnapshot pending = engine.get(id);
        assertEquals(TaskStatus.PENDING, pending.status());
        assertTrue(pending.nextAttemptAt().isAfter(pending.createdAt())
                || pending.nextAttemptAt().equals(pending.createdAt().plusMillis(30_000)));
        TaskSnapshot cancelled = engine.cancel(id);
        assertEquals(TaskStatus.CANCELLED, cancelled.status());
        Thread.sleep(30);
        assertEquals(TaskStatus.CANCELLED, engine.get(id).status());
        assertEquals(0, engine.get(id).attemptCount());

        ApiException second = assertThrows(ApiException.class, () -> engine.cancel(id));
        assertEquals(ErrorCode.CONFLICT, second.code());
        ApiException requeue = assertThrows(ApiException.class, () -> engine.requeue(id));
        assertEquals(ErrorCode.CONFLICT, requeue.code());
    }

    @Test
    void cancelsATaskWaitingForBackoff() throws InterruptedException {
        try (TaskQueueEngine slow = engine(new QueueSettings(2, 5_000, 5_000), new FailNTimesHandler())) {
            slow.start();
            String id = slow.submit(task("fail-n-times", objectMap("failTimes", 1), 3, 0, null)).task().id();
            TaskSnapshot waiting = awaitStatus(slow, id, TaskStatus.FAILED);
            assertEquals(1, waiting.attemptCount());
            assertEquals(5_000L, waiting.attempts().get(0).nextDelayMs());
            assertEquals(TaskStatus.CANCELLED, slow.cancel(id).status());
            Thread.sleep(40);
            TaskSnapshot after = slow.get(id);
            assertEquals(TaskStatus.CANCELLED, after.status());
            assertEquals(1, after.attemptCount());
        }
    }

    @Test
    void runningTaskCannotBeCancelled() throws Exception {
        BlockingHandler blocking = new BlockingHandler(1);
        try (TaskQueueEngine gated = engine(new QueueSettings(2, 10, 80), blocking)) {
            gated.start();
            String id = gated.submit(task("block", objectMap("n", 1), 2, 0, null)).task().id();
            assertTrue(blocking.awaitEntered(2, TimeUnit.SECONDS));
            TaskSnapshot running = gated.get(id);
            assertEquals(TaskStatus.RUNNING, running.status());
            ApiException conflict = assertThrows(ApiException.class, () -> gated.cancel(id));
            assertEquals(ErrorCode.CONFLICT, conflict.code());
            blocking.release();
            assertEquals(TaskStatus.SUCCEEDED, awaitStatus(gated, id, TaskStatus.SUCCEEDED).status());
        }
    }

    @Test
    void earlierDeadlineRunsFirst() {
        try (TaskQueueEngine single = engine(new QueueSettings(1, 10, 80), new EchoHandler())) {
            single.start();
            String late = single.submit(task("echo", objectMap("message", "late"), 1, 80, null)).task().id();
            String early = single.submit(task("echo", objectMap("message", "early"), 1, 15, null)).task().id();
            TaskSnapshot lateDone = awaitStatus(single, late, TaskStatus.SUCCEEDED);
            TaskSnapshot earlyDone = awaitStatus(single, early, TaskStatus.SUCCEEDED);
            Instant earlyStart = earlyDone.attempts().get(0).startedAt();
            Instant lateStart = lateDone.attempts().get(0).startedAt();
            assertTrue(earlyStart.isBefore(lateStart), earlyStart + " should be before " + lateStart);
        }
    }

    @Test
    void concurrentSubmitsWithOneKeyCreateOneTask() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(12);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<SubmitResult>> futures = new ArrayList<>();
            for (int index = 0; index < 12; index++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return engine.submit(task("echo", objectMap("message", "shared"), 1, 0, "shared-key"));
                }));
            }
            start.countDown();
            Set<String> ids = ConcurrentHashMap.newKeySet();
            int created = 0;
            for (Future<SubmitResult> future : futures) {
                SubmitResult result = future.get(5, TimeUnit.SECONDS);
                ids.add(result.task().id());
                if (result.created()) {
                    created++;
                }
            }
            assertEquals(1, ids.size());
            assertEquals(1, created);
            awaitStatus(engine, ids.iterator().next(), TaskStatus.SUCCEEDED);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void workersRunTasksConcurrently() throws Exception {
        BlockingHandler blocking = new BlockingHandler(4);
        try (TaskQueueEngine gated = engine(new QueueSettings(4, 10, 80), blocking)) {
            gated.start();
            List<String> ids = new ArrayList<>();
            for (int index = 0; index < 4; index++) {
                ids.add(gated.submit(task("block", objectMap("n", index), 1, 0, null)).task().id());
            }
            assertTrue(blocking.awaitEntered(2, TimeUnit.SECONDS));
            assertEquals(4, blocking.maxInFlight());
            blocking.release();
            for (String id : ids) {
                assertEquals(TaskStatus.SUCCEEDED, awaitStatus(gated, id, TaskStatus.SUCCEEDED).status());
            }
        }
    }

    @Test
    void listsFiltersAndStats() {
        String pending = engine.submit(task("echo", objectMap("message", "wait"), 1, 30_000, null)).task().id();
        String done = engine.submit(task("webhook-sim", objectMap("url", "https://example.com/hook"), 1, 0, null))
                .task()
                .id();
        awaitStatus(engine, done, TaskStatus.SUCCEEDED);
        assertEquals(TaskStatus.PENDING, engine.get(pending).status());

        assertEquals(List.of(pending), ids(engine.list(TaskStatus.PENDING, "echo")));
        assertEquals(List.of(done), ids(engine.list(TaskStatus.SUCCEEDED, "webhook-sim")));
        assertTrue(engine.list(TaskStatus.SUCCEEDED, "echo").isEmpty());

        QueueStats stats = engine.stats();
        assertEquals(2, stats.total());
        assertEquals(1, stats.byStatus().get("PENDING"));
        assertEquals(1, stats.byStatus().get("SUCCEEDED"));
        assertEquals(0, stats.byStatus().get("DEAD_LETTER"));
        assertEquals(0, stats.byStatus().get("RUNNING"));
        assertEquals(0, stats.byStatus().get("FAILED"));
        assertEquals(0, stats.byStatus().get("CANCELLED"));
        int sum = stats.byStatus().values().stream().mapToInt(Integer::intValue).sum();
        assertEquals(stats.total(), sum);
    }

    @Test
    void rejectsUnknownTypeAndMissingTask() {
        ApiException unknown = assertThrows(ApiException.class, () -> engine.submit(
                task("missing", objectMap("a", 1), 1, 0, null)));
        assertEquals(ErrorCode.VALIDATION, unknown.code());
        ApiException missing = assertThrows(ApiException.class, () -> engine.get("missing-id"));
        assertEquals(ErrorCode.NOT_FOUND, missing.code());
        assertThrows(IllegalArgumentException.class, () -> new TaskHandlerRegistry(List.of(new EchoHandler(), new EchoHandler())));
    }

    @Test
    void webhookFailureIsRetriedIntoTheDeadLetterQueue() {
        TaskSnapshot dead = awaitStatus(
                engine,
                engine.submit(task("webhook-sim", objectMap("url", "https://example.com/hook", "fail", true), 1, 0, null))
                        .task()
                        .id(),
                TaskStatus.DEAD_LETTER);
        assertTrue(dead.lastError().contains("rejected"));
    }

    private static TaskQueueEngine engine(QueueSettings settings, TaskHandler... handlers) {
        return new TaskQueueEngine(new TaskHandlerRegistry(Arrays.asList(handlers)), settings, Clock.systemUTC());
    }

    private static NewTask task(String type, Map<String, Object> payload, int maxAttempts, long delayMs, String key) {
        return new NewTask(type, payload, maxAttempts, delayMs, key);
    }

    private static List<String> ids(List<TaskSnapshot> tasks) {
        return tasks.stream().map(TaskSnapshot::id).toList();
    }

    private static Object nested(Map<String, Object> result, String objectField, String leaf) {
        Object child = result.get(objectField);
        if (!(child instanceof Map<?, ?> map)) {
            throw new AssertionError("missing " + objectField + " in " + result);
        }
        return map.get(leaf);
    }

    private static Map<String, Object> objectMap(Object... keysAndValues) {
        if (keysAndValues.length % 2 != 0) {
            throw new IllegalArgumentException("keys and values must come in pairs");
        }
        Map<String, Object> map = new LinkedHashMap<>();
        for (int index = 0; index < keysAndValues.length; index += 2) {
            map.put((String) keysAndValues[index], keysAndValues[index + 1]);
        }
        return map;
    }

    private static TaskSnapshot awaitStatus(TaskQueueEngine target, String id, TaskStatus status) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        TaskSnapshot last = null;
        while (System.nanoTime() < deadline) {
            last = target.get(id);
            if (last.status() == status) {
                return last;
            }
            if (isTerminal(last.status()) && last.status() != status) {
                break;
            }
            try {
                Thread.sleep(5);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new AssertionError("interrupted while waiting for " + status, ex);
            }
        }
        throw new AssertionError("expected " + status + " but last was " + describe(last));
    }

    private static boolean isTerminal(TaskStatus status) {
        return status == TaskStatus.SUCCEEDED || status == TaskStatus.DEAD_LETTER || status == TaskStatus.CANCELLED;
    }

    private static String describe(TaskSnapshot snapshot) {
        if (snapshot == null) {
            return "null";
        }
        StringBuilder builder = new StringBuilder();
        builder.append(snapshot.status()).append(" attempts=").append(snapshot.attemptCount());
        builder.append(" error=").append(snapshot.lastError());
        for (AttemptSnapshot attempt : snapshot.attempts()) {
            builder.append(" [").append(attempt.number()).append(' ').append(attempt.error()).append(']');
        }
        return builder.toString();
    }

    private static final class BlockingHandler implements TaskHandler {

        private final AtomicInteger inFlight = new AtomicInteger();
        private final AtomicInteger maxInFlight = new AtomicInteger();
        private final CountDownLatch entered;
        private final CountDownLatch release = new CountDownLatch(1);

        private BlockingHandler(int expected) {
            this.entered = new CountDownLatch(expected);
        }

        private boolean awaitEntered(long timeout, TimeUnit unit) throws InterruptedException {
            return entered.await(timeout, unit);
        }

        private void release() {
            release.countDown();
        }

        private int maxInFlight() {
            return maxInFlight.get();
        }

        @Override
        public String type() {
            return "block";
        }

        @Override
        public Map<String, Object> execute(TaskExecution execution) throws InterruptedException {
            int now = inFlight.incrementAndGet();
            maxInFlight.accumulateAndGet(now, Math::max);
            entered.countDown();
            try {
                if (!release.await(3, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("block handler was not released");
                }
            } finally {
                inFlight.decrementAndGet();
            }
            return objectMap("ok", true);
        }
    }
}
