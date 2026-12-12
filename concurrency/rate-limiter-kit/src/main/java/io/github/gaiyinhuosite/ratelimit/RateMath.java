package io.github.gaiyinhuosite.ratelimit;

import java.math.BigInteger;
import java.time.Duration;
import java.util.Objects;

/** Exact non-negative integer helpers shared by the limiters. */
final class RateMath {

    /** Fractional permit resolution. One permit is {@code SCALE} units. */
    static final long SCALE = 1_000_000L;

    private RateMath() {
    }

    static long positiveNanos(Duration duration, String name) {
        Objects.requireNonNull(duration, name);
        long nanos;
        try {
            nanos = duration.toNanos();
        } catch (ArithmeticException ex) {
            throw new IllegalArgumentException(name + " is too large", ex);
        }
        if (nanos <= 0L) {
            throw new IllegalArgumentException(name + " must be positive");
        }
        return nanos;
    }

    static long scalePermits(long permits, String name) {
        if (permits <= 0L) {
            throw new IllegalArgumentException(name + " must be positive");
        }
        if (permits > Long.MAX_VALUE / SCALE) {
            throw new IllegalArgumentException(name + " is too large");
        }
        return permits * SCALE;
    }

    static void requireClock(NanoClock clock) {
        Objects.requireNonNull(clock, "clock");
    }

    static void requirePositivePermits(int permits, long limit) {
        if (permits <= 0) {
            throw new IllegalArgumentException("permits must be positive");
        }
        if ((long) permits > limit) {
            throw new IllegalArgumentException("permits exceed limit " + limit);
        }
    }

    /** Elapsed nanos, or 0 when {@code now} is behind {@code then}. A wrapped gap saturates. */
    static long monotonicElapsed(long now, long then) {
        if (now <= then) {
            return 0L;
        }
        long delta = now - then;
        return delta < 0L ? Long.MAX_VALUE : delta;
    }

    static long saturatingAdd(long left, long right) {
        long sum = left + right;
        if (((left ^ sum) & (right ^ sum)) < 0L) {
            return left >= 0L ? Long.MAX_VALUE : Long.MIN_VALUE;
        }
        return sum;
    }

    /** {@code floor(a * b / d)}, saturated at {@link Long#MAX_VALUE}. Arguments must be non-negative. */
    static long mulDivFloor(long a, long b, long d) {
        requireMulDiv(a, b, d);
        if (a == 0L || b == 0L) {
            return 0L;
        }
        if (a > b) {
            long swap = a;
            a = b;
            b = swap;
        }
        if (a <= Long.MAX_VALUE / b) {
            return (a * b) / d;
        }
        BigInteger quotient = BigInteger.valueOf(a).multiply(BigInteger.valueOf(b)).divide(BigInteger.valueOf(d));
        if (quotient.bitLength() > 63) {
            return Long.MAX_VALUE;
        }
        return quotient.longValue();
    }

    /** {@code ceil(a * b / d)}, saturated at {@link Long#MAX_VALUE}. */
    static long mulDivCeil(long a, long b, long d) {
        requireMulDiv(a, b, d);
        if (a == 0L || b == 0L) {
            return 0L;
        }
        if (a > b) {
            long swap = a;
            a = b;
            b = swap;
        }
        if (a <= Long.MAX_VALUE / b) {
            long product = a * b;
            long floor = product / d;
            if (product % d == 0L || floor == Long.MAX_VALUE) {
                return floor;
            }
            return floor + 1L;
        }
        BigInteger product = BigInteger.valueOf(a).multiply(BigInteger.valueOf(b));
        BigInteger[] parts = product.divideAndRemainder(BigInteger.valueOf(d));
        BigInteger quotient = parts[1].signum() == 0 ? parts[0] : parts[0].add(BigInteger.ONE);
        if (quotient.bitLength() > 63) {
            return Long.MAX_VALUE;
        }
        return quotient.longValue();
    }

    /**
     * Sign of {@code a*b - c*d} for non-negative arguments. Zero when the products match.
     */
    static int compareProducts(long a, long b, long c, long d) {
        if (a < 0L || b < 0L || c < 0L || d < 0L) {
            throw new IllegalArgumentException("products require non-negative arguments");
        }
        boolean leftZero = a == 0L || b == 0L;
        boolean rightZero = c == 0L || d == 0L;
        if (leftZero || rightZero) {
            if (leftZero && rightZero) {
                return 0;
            }
            return leftZero ? -1 : 1;
        }
        boolean leftFits = a <= Long.MAX_VALUE / b;
        boolean rightFits = c <= Long.MAX_VALUE / d;
        if (leftFits && rightFits) {
            return Long.compare(a * b, c * d);
        }
        return BigInteger.valueOf(a).multiply(BigInteger.valueOf(b))
                .compareTo(BigInteger.valueOf(c).multiply(BigInteger.valueOf(d)));
    }

    private static void requireMulDiv(long a, long b, long d) {
        if (a < 0L || b < 0L || d <= 0L) {
            throw new IllegalArgumentException("mulDiv requires non-negative values and a positive divisor");
        }
    }
}
