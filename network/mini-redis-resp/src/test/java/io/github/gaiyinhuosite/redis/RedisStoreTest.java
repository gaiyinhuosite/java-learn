package io.github.gaiyinhuosite.redis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class RedisStoreTest {

    @Test
    void activeExpireRemovesAFullyExpiredSampleAcrossCycles() {
        MutableClock clock = new MutableClock();
        RedisStore store = new RedisStore(clock, 20);
        CommandExecutor exec = new CommandExecutor(store, null);
        for (int i = 0; i < 30; i++) {
            exec.execute(TestRedis.cmd("SET", "k" + i, "v", "PX", "5"));
        }
        assertEquals(30, store.keyCount());
        clock.advance(5);
        store.activeExpire();
        assertEquals(0, store.keyCount());
        assertEquals(2, store.lastActiveExpireCycles());
    }

    @Test
    void activeExpireStopsWhenLessThanAQuarterOfTheSampleIsExpired() {
        MutableClock clock = new MutableClock();
        RedisStore store = new RedisStore(clock, 20);
        CommandExecutor exec = new CommandExecutor(store, null);
        exec.execute(TestRedis.cmd("SET", "old", "1", "PX", "10"));
        for (int i = 0; i < 30; i++) {
            exec.execute(TestRedis.cmd("SET", "k" + i, "v", "PX", "100000"));
        }
        clock.advance(10);
        store.setSampler(size -> 0);
        store.activeExpire();
        assertEquals(1, store.lastActiveExpireCycles());
        assertEquals(30, store.keyCount());
        assertNull(store.get(ByteSeq.copyOf(TestRedis.ascii("old"))));
        TestRedis.assertBulk(exec.execute(TestRedis.cmd("GET", "k0")), "v");
    }

    @Test
    void liveDeadlinesAreSampledOnceAndLeftAlone() {
        MutableClock clock = new MutableClock();
        RedisStore store = new RedisStore(clock, 20);
        CommandExecutor exec = new CommandExecutor(store, null);
        for (int i = 0; i < 10; i++) {
            exec.execute(TestRedis.cmd("SET", "k" + i, "v", "PX", "1000"));
        }
        store.activeExpire();
        assertEquals(1, store.lastActiveExpireCycles());
        assertEquals(10, store.keyCount());
    }
}
