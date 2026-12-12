package io.github.gaiyinhuosite.rules.engine;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Immutable, priority-sorted snapshot. Publishing one of these through an {@code AtomicReference}
 * is the hot-swap unit: an evaluation keeps the instance it loaded and never sees a later edit.
 */
public final class RuleSet {

    private static final AtomicInteger NEXT = new AtomicInteger();
    private static final RuleSet EMPTY = new RuleSet(0, List.of());

    private final int generation;
    private final List<Rule> rules;

    private RuleSet(int generation, List<Rule> rules) {
        this.generation = generation;
        this.rules = rules;
    }

    public static RuleSet empty() {
        return EMPTY;
    }

    public static RuleSet of(List<Rule> rules) {
        if (rules == null) {
            throw new IllegalArgumentException("rules");
        }
        List<Indexed> rows = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (int i = 0; i < rules.size(); i++) {
            Rule rule = rules.get(i);
            if (rule == null) {
                throw new IllegalArgumentException("rule");
            }
            if (!ids.add(rule.id())) {
                throw new IllegalArgumentException("duplicate rule id: " + rule.id());
            }
            rows.add(new Indexed(i, rule));
        }
        rows.sort(Comparator.comparingInt((Indexed row) -> row.rule().priority()).reversed()
                .thenComparingInt(Indexed::index));
        List<Rule> sorted = new ArrayList<>(rows.size());
        for (Indexed row : rows) {
            sorted.add(row.rule());
        }
        return new RuleSet(NEXT.incrementAndGet(), List.copyOf(sorted));
    }

    public int generation() {
        return generation;
    }

    public List<Rule> rules() {
        return rules;
    }

    private record Indexed(int index, Rule rule) {
    }
}
