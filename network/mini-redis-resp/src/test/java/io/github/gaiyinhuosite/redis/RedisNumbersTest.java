package io.github.gaiyinhuosite.redis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class RedisNumbersTest {

    @Test
    void parsesCanonicalIntegers() {
        assertEquals(0L, RedisNumbers.parse(TestRedis.ascii("0")));
        assertEquals(0L, RedisNumbers.parse(TestRedis.ascii("00")));
        assertEquals(0L, RedisNumbers.parse(TestRedis.ascii("+0")));
        assertEquals(0L, RedisNumbers.parse(TestRedis.ascii("-0")));
        assertEquals(2L, RedisNumbers.parse(TestRedis.ascii("+2")));
        assertEquals(-2L, RedisNumbers.parse(TestRedis.ascii("-2")));
        assertEquals(10L, RedisNumbers.parse(TestRedis.ascii("010")));
        assertEquals(Long.MAX_VALUE, RedisNumbers.parse(TestRedis.ascii(Long.toString(Long.MAX_VALUE))));
        assertEquals(Long.MIN_VALUE, RedisNumbers.parse(TestRedis.ascii(Long.toString(Long.MIN_VALUE))));
    }

    @Test
    void rejectsJunkAndOverflow() {
        assertThrows(NumberFormatException.class, () -> RedisNumbers.parse(TestRedis.ascii("")));
        assertThrows(NumberFormatException.class, () -> RedisNumbers.parse(TestRedis.ascii("+")));
        assertThrows(NumberFormatException.class, () -> RedisNumbers.parse(TestRedis.ascii("-")));
        assertThrows(NumberFormatException.class, () -> RedisNumbers.parse(TestRedis.ascii("1a")));
        assertThrows(NumberFormatException.class, () -> RedisNumbers.parse(TestRedis.ascii(" 1")));
        assertThrows(NumberFormatException.class, () -> RedisNumbers.parse(TestRedis.ascii("1 ")));
        assertThrows(NumberFormatException.class, () -> RedisNumbers.parse(TestRedis.ascii("9223372036854775808")));
        assertThrows(NumberFormatException.class, () -> RedisNumbers.parse(TestRedis.ascii("-9223372036854775809")));
    }
}
