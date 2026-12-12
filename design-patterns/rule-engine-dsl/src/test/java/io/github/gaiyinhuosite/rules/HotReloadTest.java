package io.github.gaiyinhuosite.rules;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.gaiyinhuosite.rules.engine.Action;
import io.github.gaiyinhuosite.rules.engine.EvaluationResult;
import io.github.gaiyinhuosite.rules.engine.FactContext;
import io.github.gaiyinhuosite.rules.engine.Rule;
import io.github.gaiyinhuosite.rules.engine.RuleEngine;
import io.github.gaiyinhuosite.rules.engine.RuleSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

class HotReloadTest {

    @Test
    @Timeout(30)
    void concurrentEvaluationSeesAConsistentSnapshot() throws Exception {
        RuleEngine engine = new RuleEngine();
        engine.reload(rulesFor(0));
        int readers = 8;
        ExecutorService pool = Executors.newFixedThreadPool(readers);
        AtomicBoolean run = new AtomicBoolean(true);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Set<Integer> seen = ConcurrentHashMap.newKeySet();
        CountDownLatch entered = new CountDownLatch(readers);
        CountDownLatch finished = new CountDownLatch(readers);
        try {
            for (int i = 0; i < readers; i++) {
                pool.submit(() -> {
                    boolean announced = false;
                    try {
                        while (run.get() && failure.get() == null) {
                            if (!announced) {
                                entered.countDown();
                                announced = true;
                            }
                            FactContext ctx = FactContext.empty();
                            EvaluationResult result = engine.evaluateAll(ctx);
                            Integer version = (Integer) ctx.get("version");
                            Integer copy = (Integer) ctx.get("copy");
                            if (version == null || !version.equals(copy)) {
                                throw new AssertionError("torn snapshot " + version + " vs " + copy);
                            }
                            if (!List.of("version", "copy").equals(result.firedRuleIds())) {
                                throw new AssertionError("fired " + result.firedRuleIds());
                            }
                            seen.add(version);
                        }
                    } catch (Throwable ex) {
                        failure.compareAndSet(null, ex);
                        run.set(false);
                    } finally {
                        if (!announced) {
                            entered.countDown();
                        }
                        finished.countDown();
                    }
                });
            }
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            Thread reloader = new Thread(() -> {
                int generation = 1;
                while (seen.size() < 2 && generation < 100_000 && failure.get() == null) {
                    engine.reload(rulesFor(generation));
                    generation++;
                }
                for (int extra = 0; extra < 200 && failure.get() == null; extra++) {
                    engine.reload(rulesFor(generation));
                    generation++;
                }
            }, "rule-reload");
            reloader.start();
            reloader.join(20_000);
            assertFalse(reloader.isAlive());
            run.set(false);
            assertTrue(finished.await(15, TimeUnit.SECONDS));
            Throwable error = failure.get();
            if (error != null) {
                throw new AssertionError(error);
            }
            assertTrue(seen.size() > 1, "readers should observe a reload");
        } finally {
            run.set(false);
            pool.shutdownNow();
        }
    }

    private static RuleSet rulesFor(int generation) {
        return RuleSet.of(List.of(
                Rule.builder("version")
                        .priority(2)
                        .when("true")
                        .then(Action.named("set-version", ctx -> ctx.set("version", Integer.valueOf(generation))))
                        .build(),
                Rule.builder("copy")
                        .priority(1)
                        .when("true")
                        .then(Action.named("set-copy", ctx -> ctx.set("copy", Integer.valueOf(generation))))
                        .build()));
    }
}
