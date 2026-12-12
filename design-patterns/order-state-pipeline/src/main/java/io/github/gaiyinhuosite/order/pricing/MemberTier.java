package io.github.gaiyinhuosite.order.pricing;

/** Member price as a discount off the merchandise subtotal, in basis points. */
public enum MemberTier {
    REGULAR(0),
    SILVER(500),
    GOLD(1_000),
    PLATINUM(1_500);

    private final int offBasisPoints;

    MemberTier(int offBasisPoints) {
        this.offBasisPoints = offBasisPoints;
    }

    public int offBasisPoints() {
        return offBasisPoints;
    }
}
