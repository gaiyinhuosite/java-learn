package io.github.gaiyinhuosite.cron;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class CronSchedulerTest {

    @Test
    void manualClockFiresOnlyWhenAdvanced() {
        ManualClock clock = clock("2024-01-01T10:00:00Z");
        CronScheduler scheduler = new CronScheduler(clock);
        AtomicInteger runs = new AtomicInteger();
        ScheduledTask task = scheduler.schedule("@daily", runs::incrementAndGet);

        assertEquals(ZonedDateTime.parse("2024-01-02T00:00:00Z"), task.nextFireTime().orElseThrow());
        assertEquals(0, scheduler.triggerDue());
        assertEquals(0, runs.get());

        clock.set(Instant.parse("2024-01-02T00:00:00Z"));
        assertEquals(1, scheduler.triggerDue());
        assertEquals(1, runs.get());
        assertEquals(ZonedDateTime.parse("2024-01-03T00:00:00Z"), task.nextFireTime().orElseThrow());
        assertEquals(0, scheduler.triggerDue());

        clock.set(Instant.parse("2024-01-02T00:00:01Z"));
        assertEquals(0, scheduler.triggerDue());
        clock.set(Instant.parse("2024-01-03T00:00:00Z"));
        assertEquals(1, scheduler.triggerDue());
        assertEquals(2, runs.get());
    }

    @Test
    void missedFiringsAreCoalescedAndTheClockZoneIsLocal() {
        ManualClock clock = clock("2024-01-01T10:00:00Z");
        CronScheduler scheduler = new CronScheduler(clock);
        AtomicInteger runs = new AtomicInteger();
        ScheduledTask task = scheduler.schedule("@daily", runs::incrementAndGet);
        clock.set(Instant.parse("2024-01-05T10:00:00Z"));
        assertEquals(1, scheduler.triggerDue());
        assertEquals(1, runs.get());
        assertEquals(ZonedDateTime.parse("2024-01-06T00:00:00Z"), task.nextFireTime().orElseThrow());

        ManualClock shanghai = new ManualClock(Instant.parse("2024-01-01T00:00:00Z"), ZoneId.of("Asia/Shanghai"));
        CronScheduler local = new CronScheduler(shanghai);
        ScheduledTask midnight = local.schedule("@daily", () -> { });
        assertEquals(Instant.parse("2024-01-01T16:00:00Z"), midnight.nextFireTime().orElseThrow().toInstant());
    }

    @Test
    void oneFailureDoesNotStopOtherJobs() {
        ManualClock clock = clock("2024-06-01T00:00:00Z");
        CronScheduler scheduler = new CronScheduler(clock);
        List<String> failures = new CopyOnWriteArrayList<>();
        scheduler.setErrorHandler((task, error) -> failures.add(task.id() + ":" + error.getMessage()));
        AtomicBoolean explode = new AtomicBoolean(true);
        AtomicInteger hits = new AtomicInteger();
        ScheduledTask fragile = scheduler.schedule("fragile", "0 0 * * * *", () -> {
            if (explode.get()) {
                throw new IllegalStateException("boom");
            }
            hits.incrementAndGet();
        });
        ScheduledTask steady = scheduler.schedule("steady", "0 0 * * * *", hits::incrementAndGet);

        clock.set(Instant.parse("2024-06-01T01:00:00Z"));
        assertEquals(2, scheduler.triggerDue());
        assertEquals(1, hits.get());
        assertEquals("boom", fragile.lastError().orElseThrow().getMessage());
        assertTrue(steady.lastError().isEmpty());
        assertEquals(List.of("fragile:boom"), failures);

        explode.set(false);
        clock.set(Instant.parse("2024-06-01T02:00:00Z"));
        assertEquals(2, scheduler.triggerDue());
        assertEquals(3, hits.get());
        assertTrue(fragile.lastError().isEmpty());
    }

    @Test
    void errorHandlerFailureIsIsolated() {
        ManualClock clock = clock("2024-06-01T00:00:00Z");
        CronScheduler scheduler = new CronScheduler(clock);
        scheduler.setErrorHandler((task, error) -> {
            throw new IllegalStateException("handler");
        });
        AtomicInteger hits = new AtomicInteger();
        scheduler.schedule("fragile", "@hourly", () -> {
            throw new IllegalStateException("boom");
        });
        scheduler.schedule("steady", "@hourly", hits::incrementAndGet);
        clock.set(Instant.parse("2024-06-01T01:00:00Z"));
        assertEquals(2, scheduler.triggerDue());
        assertEquals(1, hits.get());
    }

    @Test
    void cancelPreventsLaterFiringsAndRejectsDuplicates() {
        ManualClock clock = clock("2024-06-01T00:00:00Z");
        CronScheduler scheduler = new CronScheduler(clock);
        AtomicInteger runs = new AtomicInteger();
        ScheduledTask task = scheduler.schedule("job", "@hourly", runs::incrementAndGet);
        assertEquals("job", task.id());
        assertTrue(task.cancel());
        assertFalse(task.cancel());
        assertFalse(scheduler.cancel("job"));
        assertFalse(scheduler.cancel("missing"));
        assertTrue(task.isCancelled());
        assertTrue(task.nextFireTime().isEmpty());
        assertEquals(0, scheduler.taskCount());
        clock.set(Instant.parse("2024-06-01T01:00:00Z"));
        assertEquals(0, scheduler.triggerDue());
        assertEquals(0, runs.get());

        scheduler.schedule("job", "@hourly", runs::incrementAndGet);
        assertThrows(IllegalArgumentException.class, () -> scheduler.schedule("job", "@hourly", runs::incrementAndGet));
        ScheduledTask generated = scheduler.schedule("  ", "@hourly", runs::incrementAndGet);
        assertEquals("task-1", generated.id());
        assertEquals(2, scheduler.taskCount());
    }

    @Test
    void selfCancelAndReentryRunEachJobOnce() {
        ManualClock clock = clock("2024-06-01T00:00:00Z");
        CronScheduler scheduler = new CronScheduler(clock);
        ScheduledTask[] holder = new ScheduledTask[1];
        holder[0] = scheduler.schedule("once", "@hourly", () -> holder[0].cancel());
        clock.set(Instant.parse("2024-06-01T01:00:00Z"));
        assertEquals(1, scheduler.triggerDue());
        assertTrue(holder[0].isCancelled());
        assertTrue(holder[0].nextFireTime().isEmpty());
        assertEquals(0, scheduler.triggerDue());

        ManualClock again = clock("2024-06-01T00:00:00Z");
        CronScheduler nested = new CronScheduler(again);
        List<String> order = new ArrayList<>();
        nested.schedule("a", "@hourly", () -> {
            order.add("a");
            nested.triggerDue();
        });
        nested.schedule("b", "@hourly", () -> order.add("b"));
        again.set(Instant.parse("2024-06-01T01:00:00Z"));
        assertEquals(1, nested.triggerDue());
        assertEquals(List.of("a", "b"), order);
    }

    @Test
    void shutdownSkipsLaterJobsAndRejectsNewOnes() {
        ManualClock clock = clock("2024-06-01T00:00:00Z");
        CronScheduler scheduler = new CronScheduler(clock);
        List<String> order = new ArrayList<>();
        scheduler.schedule("a", "@hourly", () -> {
            order.add("a");
            scheduler.shutdown();
        });
        scheduler.schedule("b", "@hourly", () -> order.add("b"));
        clock.set(Instant.parse("2024-06-01T01:00:00Z"));
        assertEquals(1, scheduler.triggerDue());
        assertEquals(List.of("a"), order);
        assertTrue(scheduler.isShutdown());
        assertThrows(IllegalStateException.class, () -> scheduler.schedule("@hourly", () -> { }));
        assertEquals(0, scheduler.triggerDue());

        CronException never = assertThrows(CronException.class, () -> new CronScheduler(clock).schedule("0 0 31 2 *", () -> { }));
        assertTrue(never.getMessage().contains("8"));
        CronScheduler fresh = new CronScheduler(clock);
        assertThrows(CronException.class, () -> fresh.schedule("0 0 31 2 *", () -> { }));
        assertEquals(0, fresh.taskCount());
    }

    @Test
    void backgroundThreadFiresDueWorkAndShutsDownCleanly() throws Exception {
        ManualClock clock = clock("2024-06-01T00:00:00Z");
        CronScheduler scheduler = new CronScheduler(clock);
        CountDownLatch started = new CountDownLatch(1);
        scheduler.schedule("0 0 * * * *", started::countDown);
        clock.set(Instant.parse("2024-06-01T01:00:00Z"));
        scheduler.start();
        try {
            assertTrue(started.await(2, TimeUnit.SECONDS));
            assertThrows(IllegalStateException.class, scheduler::start);
        } finally {
            scheduler.shutdown();
        }
        assertTrue(scheduler.awaitTermination(Duration.ofSeconds(2)));
        assertTrue(scheduler.isShutdown());
        assertTrue(scheduler.awaitTermination(Duration.ZERO));
    }

    @Test
    void shutdownLetsTheRunningJobFinish() throws Exception {
        ManualClock clock = clock("2024-06-01T00:00:00Z");
        CronScheduler scheduler = new CronScheduler(clock);
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicBoolean interrupted = new AtomicBoolean();
        scheduler.schedule("0 0 * * * *", () -> {
            entered.countDown();
            try {
                release.await();
            } catch (InterruptedException ex) {
                interrupted.set(true);
                Thread.currentThread().interrupt();
            }
        });
        clock.set(Instant.parse("2024-06-01T01:00:00Z"));
        scheduler.start();
        try {
            assertTrue(entered.await(2, TimeUnit.SECONDS));
            scheduler.shutdown();
            assertFalse(scheduler.awaitTermination(Duration.ofMillis(200)));
            assertFalse(interrupted.get());
            release.countDown();
            assertTrue(scheduler.awaitTermination(Duration.ofSeconds(2)));
            assertFalse(interrupted.get());
        } finally {
            release.countDown();
            scheduler.shutdown();
            scheduler.awaitTermination(Duration.ofSeconds(2));
        }
    }

    @Test
    void awaitTerminationBeforeStartIsImmediate() throws Exception {
        CronScheduler scheduler = new CronScheduler(clock("2024-01-01T00:00:00Z"));
        assertTrue(scheduler.awaitTermination(Duration.ZERO));
        assertFalse(scheduler.isShutdown());
        scheduler.close();
        assertTrue(scheduler.isShutdown());
        scheduler.close();
        assertThrows(NullPointerException.class, () -> new CronScheduler(null));
    }

    private static ManualClock clock(String instant) {
        return new ManualClock(Instant.parse(instant), ZoneOffset.UTC);
    }
}
