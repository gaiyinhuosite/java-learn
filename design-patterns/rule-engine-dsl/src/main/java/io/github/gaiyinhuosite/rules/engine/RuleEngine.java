package io.github.gaiyinhuosite.rules.engine;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Evaluates a published {@link RuleSet}. {@link #reload(RuleSet)} swaps the snapshot atomically.
 * An evaluation uses the instance it read and does not observe a reload that lands afterward.
 */
public final class RuleEngine {

    private final AtomicReference<RuleSet> published = new AtomicReference<>(RuleSet.empty());
    private final Evaluator evaluator = new Evaluator();

    public void reload(RuleSet ruleSet) {
        published.set(Objects.requireNonNull(ruleSet, "ruleSet"));
    }

    public void reload(List<Rule> rules) {
        reload(RuleSet.of(rules));
    }

    public RuleSet current() {
        return published.get();
    }

    public EvaluationResult stopOnFirstMatch(FactContext context) {
        return evaluate(context, ConflictMode.STOP_ON_FIRST_MATCH, null, Set.of());
    }

    public EvaluationResult stopOnFirstMatch(FactContext context, String group) {
        return evaluate(context, ConflictMode.STOP_ON_FIRST_MATCH, group, Set.of());
    }

    public EvaluationResult stopOnFirstMatch(FactContext context, String group, Set<String> tags) {
        return evaluate(context, ConflictMode.STOP_ON_FIRST_MATCH, group, tags);
    }

    public EvaluationResult evaluateAll(FactContext context) {
        return evaluate(context, ConflictMode.EVALUATE_ALL, null, Set.of());
    }

    public EvaluationResult evaluateAll(FactContext context, String group) {
        return evaluate(context, ConflictMode.EVALUATE_ALL, group, Set.of());
    }

    public EvaluationResult evaluateAll(FactContext context, String group, Set<String> tags) {
        return evaluate(context, ConflictMode.EVALUATE_ALL, group, tags);
    }

    private EvaluationResult evaluate(FactContext context, ConflictMode mode, String group, Set<String> tags) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(mode, "mode");
        Set<String> filter = tags == null ? Set.of() : Set.copyOf(tags);
        RuleSet snapshot = published.get();
        long started = System.nanoTime();
        List<RuleTrace> entries = new ArrayList<>();
        List<String> fired = new ArrayList<>();
        boolean open = true;
        for (Rule rule : snapshot.rules()) {
            if (!selects(rule, group, filter)) {
                continue;
            }
            if (!open) {
                entries.add(skipped(rule));
                continue;
            }
            long ruleStarted = System.nanoTime();
            Object value = evaluator.eval(rule.condition(), context);
            boolean matched = evaluator.asBoolean(value, rule.condition());
            List<String> actionNames = List.of();
            if (matched) {
                List<String> names = new ArrayList<>();
                for (Action action : rule.actions()) {
                    action.execute(context);
                    names.add(action.name());
                }
                actionNames = List.copyOf(names);
                fired.add(rule.id());
                if (mode == ConflictMode.STOP_ON_FIRST_MATCH) {
                    open = false;
                }
            }
            long elapsed = Math.max(0L, System.nanoTime() - ruleStarted);
            entries.add(new RuleTrace(
                    rule.id(),
                    rule.name(),
                    rule.priority(),
                    rule.group(),
                    rule.tags(),
                    rule.expression(),
                    matched ? RuleOutcome.MATCHED : RuleOutcome.NOT_MATCHED,
                    Boolean.valueOf(matched),
                    actionNames,
                    elapsed));
        }
        long total = Math.max(0L, System.nanoTime() - started);
        return new EvaluationResult(
                fired,
                new ExecutionTrace(mode, snapshot.generation(), entries, total));
    }

    private static boolean selects(Rule rule, String group, Set<String> tags) {
        if (group != null && !group.equals(rule.group())) {
            return false;
        }
        if (tags.isEmpty()) {
            return true;
        }
        for (String tag : rule.tags()) {
            if (tags.contains(tag)) {
                return true;
            }
        }
        return false;
    }

    private static RuleTrace skipped(Rule rule) {
        return new RuleTrace(
                rule.id(),
                rule.name(),
                rule.priority(),
                rule.group(),
                rule.tags(),
                rule.expression(),
                RuleOutcome.SKIPPED,
                null,
                List.of(),
                0L);
    }
}
