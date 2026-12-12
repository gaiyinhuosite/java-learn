package io.github.gaiyinhuosite.ratelimit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class RateMathTest {

    @Test
    void mulDivFloorAndCeilMatchSmallValues() {
        assertEquals(0L, RateMath.mulDivFloor(0, 5, 3));
        assertEquals(0L, RateMath.mulDivCeil(0, 5, 3));
        assertEquals(33L, RateMath.mulDivFloor(10, 10, 3));
        assertEquals(34L, RateMath.mulDivCeil(10, 10, 3));
        assertEquals(20L, RateMath.mulDivCeil(10, 10, 5));
        assertEquals(0L, RateMath.mulDivFloor(1, 1, 2));
        assertEquals(1L, RateMath.mulDivCeil(1, 1, 2));
    }

    @Test
    void mulDivUsesAWideProductWhenTheLongMultiplyWouldOverflow() {
        assertEquals(Long.MAX_VALUE, RateMath.mulDivFloor(Long.MAX_VALUE, 2, 2));
        assertEquals(Long.MAX_VALUE, RateMath.mulDivFloor(1L << 62, 4, 2));
        assertEquals((1L << 62) + (1L << 61), RateMath.mulDivFloor(1L << 62, 3, 2));
        assertEquals((1L << 62) + (1L << 61), RateMath.mulDivCeil(1L << 62, 3, 2));
    }

    @Test
    void compareProductsAgreesWithTheWideMultiply() {
        assertEquals(0, RateMath.compareProducts(6, 4, 8, 3));
        assertEquals(-1, RateMath.compareProducts(2, 2, 5, 5));
        assertEquals(1, RateMath.compareProducts(Long.MAX_VALUE, 3, Long.MAX_VALUE, 2));
        assertEquals(0, RateMath.compareProducts(0, 9, 4, 0));
    }

    @Test
    void saturatingAddStaysAtTheEnds() {
        assertEquals(5L, RateMath.saturatingAdd(2, 3));
        assertEquals(Long.MAX_VALUE, RateMath.saturatingAdd(Long.MAX_VALUE, 1));
        assertEquals(Long.MIN_VALUE, RateMath.saturatingAdd(Long.MIN_VALUE, -1));
    }

    @Test
    void mulDivRejectsANonPositiveDivisor() {
        assertThrows(IllegalArgumentException.class, () -> RateMath.mulDivFloor(1, 1, 0));
        assertThrows(IllegalArgumentException.class, () -> RateMath.mulDivCeil(-1, 1, 2));
    }
}
