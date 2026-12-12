package io.github.gaiyinhuosite.rules.engine;

/**
 * How several matching rules in one snapshot are applied.
 */
public enum ConflictMode {
    /** Highest priority match runs, and the rest of the selected rules are skipped. */
    STOP_ON_FIRST_MATCH,
    /** Every match runs, highest priority first. */
    EVALUATE_ALL
}
