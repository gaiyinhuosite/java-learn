package io.github.gaiyinhuosite.order.pricing;

/** A store promotion: if the payable is at least {@code minimumCents}, take {@code offCents} off. */
public record ThresholdRule(long minimumCents, long offCents) {

    public ThresholdRule {
        if (minimumCents < 0 || offCents <= 0) {
            throw new IllegalArgumentException("rule");
        }
    }
}
