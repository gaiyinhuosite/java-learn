package io.github.gaiyinhuosite.bloom;

/**
 * Optimal Bloom-filter dimensions.
 *
 * <p>{@code m = ceil(-n ln(p) / (ln 2)^2)} bits and {@code k = round((m / n) ln 2)} hashes
 * are the standard choice that minimizes {@code p} for a given {@code m}, or minimizes {@code m}
 * for a target {@code p}. {@code k} is clamped to {@code [1, 256]}.
 */
final class Sizing {

    private static final double LN2 = Math.log(2.0d);
    private static final double LN2_SQUARED = LN2 * LN2;
    static final int MAX_HASHES = 256;

    private Sizing() {
    }

    static int bits(long expectedInsertions, double falsePositiveRate) {
        checkRate(expectedInsertions, falsePositiveRate);
        double value = -expectedInsertions * Math.log(falsePositiveRate) / LN2_SQUARED;
        if (Double.isNaN(value) || Double.isInfinite(value) || value > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("bit array is too large");
        }
        int bits = (int) Math.ceil(value);
        return Math.max(bits, 1);
    }

    static int hashes(long expectedInsertions, int bits) {
        double value = (bits / (double) expectedInsertions) * LN2;
        long rounded = Math.round(value);
        if (rounded < 1L) {
            return 1;
        }
        if (rounded > MAX_HASHES) {
            throw new IllegalArgumentException("hash count is too large");
        }
        return (int) rounded;
    }

    static void checkRate(long expectedInsertions, double falsePositiveRate) {
        if (expectedInsertions < 1L) {
            throw new IllegalArgumentException("expectedInsertions must be >= 1");
        }
        if (!(falsePositiveRate > 0.0d && falsePositiveRate < 1.0d)) {
            throw new IllegalArgumentException("targetFalsePositiveRate must be in (0, 1)");
        }
    }
}
