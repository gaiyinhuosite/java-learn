package io.github.gaiyinhuosite.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.gaiyinhuosite.rules.engine.Action;
import io.github.gaiyinhuosite.rules.engine.ConflictMode;
import io.github.gaiyinhuosite.rules.engine.EvaluationResult;
import io.github.gaiyinhuosite.rules.engine.FactContext;
import io.github.gaiyinhuosite.rules.engine.Rule;
import io.github.gaiyinhuosite.rules.engine.RuleEngine;
import io.github.gaiyinhuosite.rules.engine.RuleOutcome;
import io.github.gaiyinhuosite.rules.engine.RuleSet;
import io.github.gaiyinhuosite.rules.engine.RuleTrace;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class EngineTest {

    @Test
    void stopOnFirstMatchSkipsLowerPriorityRules() {
        RuleEngine engine = new RuleEngine();
        engine.reload(List.of(
                marking("low", 1, "true", "low"),
                marking("high", 10, "true", "high"),
                marking("mid", 5, "false", "mid")));
        FactContext ctx = FactContext.empty();
        EvaluationResult result = engine.stopOnFirstMatch(ctx);

        assertEquals(List.of("high"), result.firedRuleIds());
        assertEquals("high", ctx.get("winner"));
        assertEquals(ConflictMode.STOP_ON_FIRST_MATCH, result.trace().mode());
        assertEquals(3, result.trace().entries().size());

        RuleTrace high = result.trace().entries().get(0);
        assertEquals("high", high.ruleId());
        assertEquals(10, high.priority());
        assertEquals(RuleOutcome.MATCHED, high.outcome());
        assertEquals(Boolean.TRUE, high.matched());
        assertEquals(List.of("set-winner"), high.actions());
        assertEquals("true", high.condition());
        assertTrue(high.elapsedNanos() >= 0L);

        RuleTrace mid = result.trace().entries().get(1);
        assertEquals(RuleOutcome.SKIPPED, mid.outcome());
        assertNull(mid.matched());
        assertTrue(mid.actions().isEmpty());
        assertEquals(0L, mid.elapsedNanos());

        RuleTrace low = result.trace().entries().get(2);
        assertEquals(RuleOutcome.SKIPPED, low.outcome());
        assertAuditTime(result);
    }

    @Test
    void evaluateAllRunsEveryMatchHighestPriorityFirst() {
        RuleEngine engine = new RuleEngine();
        engine.reload(List.of(
                marking("low", 1, "true", "low"),
                marking("high", 10, "true", "high")));
        FactContext ctx = FactContext.empty();
        EvaluationResult result = engine.evaluateAll(ctx);

        assertEquals(List.of("high", "low"), result.firedRuleIds());
        assertEquals("low", ctx.get("winner"));
        assertEquals(ConflictMode.EVALUATE_ALL, result.trace().mode());
        assertEquals(RuleOutcome.MATCHED, result.trace().entries().get(0).outcome());
        assertEquals(RuleOutcome.MATCHED, result.trace().entries().get(1).outcome());
        assertAuditTime(result);
    }

    @Test
    void equalPriorityKeepsInsertionOrder() {
        RuleEngine engine = new RuleEngine();
        engine.reload(List.of(
                marking("first", 5, "true", "first"),
                marking("second", 5, "true", "second")));

        FactContext exclusive = FactContext.empty();
        assertEquals(List.of("first"), engine.stopOnFirstMatch(exclusive).firedRuleIds());
        assertEquals("first", exclusive.get("winner"));

        FactContext agenda = FactContext.empty();
        assertEquals(List.of("first", "second"), engine.evaluateAll(agenda).firedRuleIds());
        assertEquals("second", agenda.get("winner"));
    }

    @Test
    void unmatchedRuleDoesNotSkipTheRest() {
        RuleEngine engine = new RuleEngine();
        engine.reload(List.of(
                marking("no", 10, "false", "no"),
                marking("yes", 1, "true", "yes")));
        EvaluationResult result = engine.stopOnFirstMatch(FactContext.empty());
        assertEquals(List.of("yes"), result.firedRuleIds());
        assertEquals(RuleOutcome.NOT_MATCHED, result.trace().entries().get(0).outcome());
        assertEquals(Boolean.FALSE, result.trace().entries().get(0).matched());
        assertEquals(RuleOutcome.MATCHED, result.trace().entries().get(1).outcome());
    }

    @Test
    void laterRulesSeeEarlierActionsInAgendaMode() {
        Rule high = Rule.builder("high")
                .priority(10)
                .when("true")
                .then(Action.named("mark", ctx -> ctx.set("marked", Boolean.TRUE)))
                .build();
        Rule low = Rule.builder("low")
                .priority(1)
                .when("marked == true")
                .then(Action.named("see", ctx -> ctx.set("seen", Boolean.TRUE)))
                .build();
        RuleEngine engine = new RuleEngine();
        engine.reload(List.of(low, high));

        FactContext agenda = FactContext.empty();
        assertEquals(List.of("high", "low"), engine.evaluateAll(agenda).firedRuleIds());
        assertEquals(Boolean.TRUE, agenda.get("seen"));

        FactContext exclusive = FactContext.empty();
        assertEquals(List.of("high"), engine.stopOnFirstMatch(exclusive).firedRuleIds());
        assertNull(exclusive.get("seen"));
    }

    @Test
    void groupAndTagFiltersDropOtherRules() {
        Rule discount = Rule.builder("discount")
                .group("discount")
                .tags("pricing", "vip")
                .when("true")
                .then(Action.named("d", ctx -> ctx.set("d", Boolean.TRUE)))
                .build();
        Rule risk = Rule.builder("risk")
                .group("risk")
                .tags("fraud")
                .priority(50)
                .when("true")
                .then(Action.named("r", ctx -> ctx.set("r", Boolean.TRUE)))
                .build();
        RuleEngine engine = new RuleEngine();
        engine.reload(List.of(discount, risk));

        EvaluationResult byGroup = engine.evaluateAll(FactContext.empty(), "risk");
        assertEquals(List.of("risk"), byGroup.firedRuleIds());
        assertEquals(1, byGroup.trace().entries().size());
        assertEquals(List.of("fraud"), byGroup.trace().entries().get(0).tags());

        EvaluationResult byTag = engine.stopOnFirstMatch(FactContext.empty(), null, Set.of("pricing"));
        assertEquals(List.of("discount"), byTag.firedRuleIds());

        EvaluationResult either = engine.evaluateAll(FactContext.empty(), null, Set.of("vip", "missing"));
        assertEquals(List.of("discount"), either.firedRuleIds());

        EvaluationResult bothFilters = engine.evaluateAll(FactContext.empty(), "discount", Set.of("fraud"));
        assertTrue(bothFilters.firedRuleIds().isEmpty());
        assertTrue(bothFilters.trace().entries().isEmpty());

        EvaluationResult none = engine.evaluateAll(FactContext.empty(), null, Set.of("other"));
        assertTrue(none.firedRuleIds().isEmpty());
    }

    @Test
    void reloadPublishesANewSnapshot() {
        RuleEngine engine = new RuleEngine();
        EvaluationResult empty = engine.evaluateAll(FactContext.empty());
        assertTrue(empty.firedRuleIds().isEmpty());
        assertEquals(0, empty.trace().generation());

        RuleSet first = RuleSet.of(List.of(marking("version", 1, "true", "1")));
        engine.reload(first);
        FactContext one = FactContext.empty();
        EvaluationResult firstResult = engine.evaluateAll(one);
        assertEquals("1", one.get("winner"));
        assertEquals(first.generation(), firstResult.trace().generation());

        RuleSet second = RuleSet.of(List.of(marking("version", 1, "true", "2")));
        engine.reload(second);
        FactContext two = FactContext.empty();
        EvaluationResult secondResult = engine.evaluateAll(two);
        assertEquals("2", two.get("winner"));
        assertEquals(second.generation(), secondResult.trace().generation());
        assertNotEquals(first.generation(), second.generation());
    }

    @Test
    void duplicateRuleIdIsRejected() {
        Rule left = Rule.builder("same").when("true").build();
        Rule right = Rule.builder("same").when("false").build();
        assertThrows(IllegalArgumentException.class, () -> RuleSet.of(List.of(left, right)));
    }

    @Test
    void matchedRuleRunsActionsInOrder() {
        Rule rule = Rule.builder("steps")
                .when("true")
                .then(
                        Action.named("one", ctx -> ctx.set("n", "one")),
                        Action.named("two", ctx -> ctx.add("flags", "a")))
                .then(Action.named("three", ctx -> ctx.add("flags", "b")))
                .build();
        RuleEngine engine = new RuleEngine();
        engine.reload(List.of(rule));
        FactContext ctx = FactContext.empty();
        EvaluationResult result = engine.evaluateAll(ctx);
        assertEquals(List.of("one", "two", "three"), result.trace().entries().get(0).actions());
        assertEquals("one", ctx.get("n"));
        assertEquals(List.of("a", "b"), ctx.get("flags"));
    }

    private static Rule marking(String id, int priority, String when, String value) {
        return Rule.builder(id)
                .priority(priority)
                .group("g")
                .tags("pricing")
                .when(when)
                .then(Action.named("set-winner", ctx -> ctx.set("winner", value)))
                .build();
    }

    private static void assertAuditTime(EvaluationResult result) {
        long sum = 0L;
        for (RuleTrace entry : result.trace().entries()) {
            assertTrue(entry.elapsedNanos() >= 0L);
            sum += entry.elapsedNanos();
        }
        assertTrue(result.trace().elapsedNanos() >= sum);
    }
}
