package io.github.gaiyinhuosite.redis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import org.junit.jupiter.api.Test;

class CommandExecutorTest {

    @Test
    void pingEchoAndQuit() {
        CommandExecutor exec = TestRedis.executor(new MutableClock());
        TestRedis.assertSimple(exec.execute(TestRedis.cmd("PING")), "PONG");
        TestRedis.assertBulk(exec.execute(TestRedis.cmd("ping", "hi")), "hi");
        TestRedis.assertError(
                exec.execute(TestRedis.cmd("PING", "a", "b")),
                "ERR wrong number of arguments for 'ping' command");
        TestRedis.assertBulk(exec.execute(TestRedis.cmd("ECHO", "x")), "x");
        TestRedis.assertError(exec.execute(TestRedis.cmd("ECHO")), "ERR wrong number of arguments for 'echo' command");
        assertFalse(exec.quitRequested());
        TestRedis.assertSimple(exec.execute(TestRedis.cmd("QUIT")), "OK");
        assertTrue(exec.quitRequested());
        TestRedis.assertError(exec.execute(TestRedis.cmd("QUIT", "x")), "ERR wrong number of arguments for 'quit' command");
        assertFalse(exec.quitRequested());
    }

    @Test
    void setGetDelAndExistsAreCaseInsensitiveOnTheCommandOnly() {
        MutableClock clock = new MutableClock();
        CommandExecutor exec = TestRedis.executor(clock);
        TestRedis.assertSimple(exec.execute(TestRedis.cmd("set", "Key", "v1")), "OK");
        TestRedis.assertBulk(exec.execute(TestRedis.cmd("GET", "Key")), "v1");
        TestRedis.assertNullBulk(exec.execute(TestRedis.cmd("GET", "key")));
        TestRedis.assertSimple(exec.execute(TestRedis.cmd("SET", "Key", "v2")), "OK");
        TestRedis.assertBulk(exec.execute(TestRedis.cmd("GET", "Key")), "v2");
        TestRedis.assertInt(exec.execute(TestRedis.cmd("EXISTS", "Key", "Key", "missing")), 2);
        TestRedis.assertInt(exec.execute(TestRedis.cmd("DEL", "Key", "Key", "missing")), 1);
        TestRedis.assertInt(exec.execute(TestRedis.cmd("DEL", "Key")), 0);
        TestRedis.assertNullBulk(exec.execute(TestRedis.cmd("GET", "Key")));
        TestRedis.assertInt(exec.execute(TestRedis.cmd("EXISTS", "Key")), 0);
    }

    @Test
    void binaryKeyAndValueRoundTrip() {
        CommandExecutor exec = TestRedis.executor(new MutableClock());
        byte[] key = {0, 1, (byte) 255};
        byte[] value = {2, 0, (byte) 255};
        TestRedis.assertSimple(exec.execute(java.util.List.of(TestRedis.ascii("SET"), key, value)), "OK");
        TestRedis.assertBulk(exec.execute(java.util.List.of(TestRedis.ascii("GET"), key)), value);
    }

    @Test
    void setNxXxAndOptionErrors() {
        CommandExecutor exec = TestRedis.executor(new MutableClock());
        TestRedis.assertSimple(exec.execute(TestRedis.cmd("SET", "k", "1", "NX")), "OK");
        TestRedis.assertNullBulk(exec.execute(TestRedis.cmd("SET", "k", "2", "nx")));
        TestRedis.assertBulk(exec.execute(TestRedis.cmd("GET", "k")), "1");
        TestRedis.assertNullBulk(exec.execute(TestRedis.cmd("SET", "missing", "1", "XX")));
        TestRedis.assertSimple(exec.execute(TestRedis.cmd("SET", "k", "3", "XX")), "OK");
        TestRedis.assertBulk(exec.execute(TestRedis.cmd("GET", "k")), "3");
        TestRedis.assertError(exec.execute(TestRedis.cmd("SET", "k", "1", "NX", "XX")), CommandExecutor.SYNTAX);
        TestRedis.assertError(exec.execute(TestRedis.cmd("SET", "k", "1", "EX", "1", "PX", "1")), CommandExecutor.SYNTAX);
        TestRedis.assertError(exec.execute(TestRedis.cmd("SET", "k", "1", "EX")), CommandExecutor.SYNTAX);
        TestRedis.assertError(exec.execute(TestRedis.cmd("SET", "k", "1", "PX", "nope")), CommandExecutor.NOT_INTEGER);
        TestRedis.assertError(exec.execute(TestRedis.cmd("SET", "k", "1", "EX", "0")), CommandExecutor.BAD_EXPIRE);
        TestRedis.assertError(exec.execute(TestRedis.cmd("SET", "k", "1", "PX", "-5")), CommandExecutor.BAD_EXPIRE);
        TestRedis.assertError(exec.execute(TestRedis.cmd("SET", "k", "1", "KEEP")), CommandExecutor.SYNTAX);
        TestRedis.assertError(exec.execute(TestRedis.cmd("SET", "k")), "ERR wrong number of arguments for 'set' command");
    }

    @Test
    void nxSucceedsOnAnExpiredKeyAndXxDoesNot() {
        MutableClock clock = new MutableClock();
        CommandExecutor exec = TestRedis.executor(clock);
        TestRedis.assertSimple(exec.execute(TestRedis.cmd("SET", "k", "1", "PX", "10")), "OK");
        clock.advance(10);
        TestRedis.assertSimple(exec.execute(TestRedis.cmd("SET", "k", "2", "NX")), "OK");
        TestRedis.assertBulk(exec.execute(TestRedis.cmd("GET", "k")), "2");
        clock.advance(0);
        exec.execute(TestRedis.cmd("PEXPIRE", "k", "5"));
        clock.advance(5);
        TestRedis.assertNullBulk(exec.execute(TestRedis.cmd("SET", "k", "3", "XX")));
        TestRedis.assertNullBulk(exec.execute(TestRedis.cmd("GET", "k")));
    }

    @Test
    void ttlRoundsToNearestSecondAndPassiveExpiryDeletesOnRead() {
        MutableClock clock = new MutableClock();
        CommandExecutor exec = TestRedis.executor(clock);
        TestRedis.assertSimple(exec.execute(TestRedis.cmd("SET", "k", "v", "PX", "2500")), "OK");
        TestRedis.assertInt(exec.execute(TestRedis.cmd("PTTL", "k")), 2500);
        TestRedis.assertInt(exec.execute(TestRedis.cmd("TTL", "k")), 3);
        clock.advance(2000);
        TestRedis.assertInt(exec.execute(TestRedis.cmd("PTTL", "k")), 500);
        TestRedis.assertInt(exec.execute(TestRedis.cmd("TTL", "k")), 1);
        clock.advance(400);
        TestRedis.assertInt(exec.execute(TestRedis.cmd("TTL", "k")), 0);
        TestRedis.assertBulk(exec.execute(TestRedis.cmd("GET", "k")), "v");
        clock.advance(100);
        TestRedis.assertInt(exec.execute(TestRedis.cmd("TTL", "k")), -2);
        TestRedis.assertNullBulk(exec.execute(TestRedis.cmd("GET", "k")));
        TestRedis.assertInt(exec.execute(TestRedis.cmd("TTL", "missing")), -2);
    }

    @Test
    void setWithoutExpiryClearsTheDeadlineAndIncrKeepsIt() {
        MutableClock clock = new MutableClock();
        CommandExecutor exec = TestRedis.executor(clock);
        exec.execute(TestRedis.cmd("SET", "k", "1", "EX", "10"));
        TestRedis.assertInt(exec.execute(TestRedis.cmd("TTL", "k")), 10);
        exec.execute(TestRedis.cmd("SET", "k", "1"));
        TestRedis.assertInt(exec.execute(TestRedis.cmd("TTL", "k")), -1);
        exec.execute(TestRedis.cmd("PEXPIRE", "k", "5000"));
        TestRedis.assertInt(exec.execute(TestRedis.cmd("INCR", "k")), 2);
        TestRedis.assertInt(exec.execute(TestRedis.cmd("PTTL", "k")), 5000);
        TestRedis.assertInt(exec.execute(TestRedis.cmd("PERSIST", "k")), 1);
        TestRedis.assertInt(exec.execute(TestRedis.cmd("PERSIST", "k")), 0);
        TestRedis.assertInt(exec.execute(TestRedis.cmd("TTL", "k")), -1);
    }

    @Test
    void expireZeroDeletesAndNegativeIsRejected() {
        MutableClock clock = new MutableClock();
        CommandExecutor exec = TestRedis.executor(clock);
        TestRedis.assertInt(exec.execute(TestRedis.cmd("EXPIRE", "missing", "1")), 0);
        exec.execute(TestRedis.cmd("SET", "k", "v"));
        TestRedis.assertInt(exec.execute(TestRedis.cmd("EXPIRE", "k", "0")), 1);
        TestRedis.assertNullBulk(exec.execute(TestRedis.cmd("GET", "k")));
        exec.execute(TestRedis.cmd("SET", "k", "v"));
        TestRedis.assertError(exec.execute(TestRedis.cmd("PEXPIRE", "k", "-1")), CommandExecutor.BAD_EXPIRE);
        TestRedis.assertError(exec.execute(TestRedis.cmd("EXPIRE", "k", "no")), CommandExecutor.NOT_INTEGER);
        TestRedis.assertBulk(exec.execute(TestRedis.cmd("GET", "k")), "v");
    }

    @Test
    void incrAndDecrCoverCreationOverflowAndWrongType() {
        CommandExecutor exec = TestRedis.executor(new MutableClock());
        TestRedis.assertInt(exec.execute(TestRedis.cmd("INCR", "n")), 1);
        TestRedis.assertInt(exec.execute(TestRedis.cmd("INCR", "n")), 2);
        TestRedis.assertInt(exec.execute(TestRedis.cmd("DECR", "n")), 1);
        TestRedis.assertInt(exec.execute(TestRedis.cmd("DECR", "fresh")), -1);
        exec.execute(TestRedis.cmd("SET", "pad", "010"));
        TestRedis.assertInt(exec.execute(TestRedis.cmd("INCR", "pad")), 11);
        exec.execute(TestRedis.cmd("SET", "plus", "+5"));
        TestRedis.assertInt(exec.execute(TestRedis.cmd("INCR", "plus")), 6);
        exec.execute(TestRedis.cmd("SET", "bad", "12a"));
        TestRedis.assertError(exec.execute(TestRedis.cmd("INCR", "bad")), CommandExecutor.NOT_INTEGER);
        TestRedis.assertBulk(exec.execute(TestRedis.cmd("GET", "bad")), "12a");
        exec.execute(TestRedis.cmd("SET", "top", Long.toString(Long.MAX_VALUE)));
        TestRedis.assertError(exec.execute(TestRedis.cmd("INCR", "top")), CommandExecutor.NOT_INTEGER);
        TestRedis.assertBulk(exec.execute(TestRedis.cmd("GET", "top")), Long.toString(Long.MAX_VALUE));
        exec.execute(TestRedis.cmd("SET", "bot", Long.toString(Long.MIN_VALUE)));
        TestRedis.assertError(exec.execute(TestRedis.cmd("DECR", "bot")), CommandExecutor.NOT_INTEGER);
        TestRedis.assertBulk(exec.execute(TestRedis.cmd("GET", "bot")), Long.toString(Long.MIN_VALUE));
        exec.execute(TestRedis.cmd("LPUSH", "list", "a"));
        TestRedis.assertError(exec.execute(TestRedis.cmd("INCR", "list")), CommandExecutor.WRONG_TYPE);
    }

    @Test
    void listsPushPopRangeAndDropTheKeyWhenEmpty() {
        CommandExecutor exec = TestRedis.executor(new MutableClock());
        TestRedis.assertInt(exec.execute(TestRedis.cmd("LPUSH", "k", "a", "b")), 2);
        TestRedis.assertInt(exec.execute(TestRedis.cmd("RPUSH", "k", "c")), 3);
        TestRedis.assertBulks(exec.execute(TestRedis.cmd("LRANGE", "k", "0", "-1")), "b", "a", "c");
        TestRedis.assertBulks(exec.execute(TestRedis.cmd("LRANGE", "k", "-2", "-1")), "a", "c");
        TestRedis.assertBulks(exec.execute(TestRedis.cmd("LRANGE", "k", "-100", "0")), "b");
        TestRedis.assertBulks(exec.execute(TestRedis.cmd("LRANGE", "k", "5", "10")));
        TestRedis.assertBulks(exec.execute(TestRedis.cmd("LRANGE", "missing", "0", "-1")));
        TestRedis.assertInt(exec.execute(TestRedis.cmd("LLEN", "k")), 3);
        TestRedis.assertInt(exec.execute(TestRedis.cmd("LLEN", "missing")), 0);
        TestRedis.assertBulk(exec.execute(TestRedis.cmd("LPOP", "k")), "b");
        TestRedis.assertBulk(exec.execute(TestRedis.cmd("RPOP", "k")), "c");
        TestRedis.assertBulk(exec.execute(TestRedis.cmd("LPOP", "k")), "a");
        TestRedis.assertNullBulk(exec.execute(TestRedis.cmd("LPOP", "k")));
        TestRedis.assertInt(exec.execute(TestRedis.cmd("EXISTS", "k")), 0);
        TestRedis.assertError(exec.execute(TestRedis.cmd("LRANGE", "k", "x", "1")), CommandExecutor.NOT_INTEGER);
        exec.execute(TestRedis.cmd("SET", "s", "v"));
        TestRedis.assertError(exec.execute(TestRedis.cmd("LPUSH", "s", "a")), CommandExecutor.WRONG_TYPE);
        TestRedis.assertError(exec.execute(TestRedis.cmd("LLEN", "s")), CommandExecutor.WRONG_TYPE);
        exec.execute(TestRedis.cmd("LPUSH", "s2", "a"));
        TestRedis.assertError(exec.execute(TestRedis.cmd("GET", "s2")), CommandExecutor.WRONG_TYPE);
        exec.execute(TestRedis.cmd("SET", "s2", "now-string"));
        TestRedis.assertBulk(exec.execute(TestRedis.cmd("GET", "s2")), "now-string");
    }

    @Test
    void hashesKeepInsertionOrderAndDisappearWhenEmpty() {
        MutableClock clock = new MutableClock();
        CommandExecutor exec = TestRedis.executor(clock);
        TestRedis.assertInt(exec.execute(TestRedis.cmd("HSET", "h", "f1", "v1", "f2", "v2")), 2);
        TestRedis.assertInt(exec.execute(TestRedis.cmd("HSET", "h", "f1", "v3", "f3", "v4")), 1);
        TestRedis.assertBulk(exec.execute(TestRedis.cmd("HGET", "h", "f1")), "v3");
        TestRedis.assertNullBulk(exec.execute(TestRedis.cmd("HGET", "h", "missing")));
        TestRedis.assertNullBulk(exec.execute(TestRedis.cmd("HGET", "missing", "f")));
        TestRedis.assertBulks(exec.execute(TestRedis.cmd("HGETALL", "h")), "f1", "v3", "f2", "v2", "f3", "v4");
        TestRedis.assertBulks(exec.execute(TestRedis.cmd("HGETALL", "missing")));
        TestRedis.assertInt(exec.execute(TestRedis.cmd("PEXPIRE", "h", "8000")), 1);
        TestRedis.assertInt(exec.execute(TestRedis.cmd("HSET", "h", "f4", "v5")), 1);
        TestRedis.assertInt(exec.execute(TestRedis.cmd("PTTL", "h")), 8000);
        TestRedis.assertInt(exec.execute(TestRedis.cmd("HDEL", "h", "f2", "f2", "nope")), 1);
        TestRedis.assertInt(exec.execute(TestRedis.cmd("HDEL", "h", "f1", "f3", "f4")), 3);
        TestRedis.assertInt(exec.execute(TestRedis.cmd("EXISTS", "h")), 0);
        TestRedis.assertError(exec.execute(TestRedis.cmd("HSET", "h", "only-field")), "ERR wrong number of arguments for 'hset' command");
        exec.execute(TestRedis.cmd("SET", "s", "v"));
        TestRedis.assertError(exec.execute(TestRedis.cmd("HGET", "s", "f")), CommandExecutor.WRONG_TYPE);
        TestRedis.assertError(exec.execute(TestRedis.cmd("HGETALL", "s")), CommandExecutor.WRONG_TYPE);
    }

    @Test
    void infoCountsDictionaryEntriesIncludingNotYetEvictedKeys() {
        MutableClock clock = new MutableClock();
        CommandExecutor exec = TestRedis.executor(clock);
        exec.bindClients(() -> 3);
        exec.execute(TestRedis.cmd("SET", "k", "v", "PX", "10"));
        Map<String, String> before = TestRedis.infoFields(exec.execute(TestRedis.cmd("INFO")));
        assertEquals("1", before.get("keys"));
        assertEquals("3", before.get("connected_clients"));
        assertEquals("2", before.get("total_commands_processed"));
        assertEquals("1.0.0", before.get("redis_version"));
        clock.advance(10);
        Map<String, String> still = TestRedis.infoFields(exec.execute(TestRedis.cmd("INFO")));
        assertEquals("1", still.get("keys"));
        TestRedis.assertNullBulk(exec.execute(TestRedis.cmd("GET", "k")));
        Map<String, String> after = TestRedis.infoFields(exec.execute(TestRedis.cmd("INFO")));
        assertEquals("0", after.get("keys"));
    }

    @Test
    void unknownCommandAndEmptyArray() {
        CommandExecutor exec = TestRedis.executor(new MutableClock());
        TestRedis.assertError(exec.execute(TestRedis.cmd("NOPE")), "ERR unknown command 'NOPE'");
        TestRedis.assertError(exec.execute(java.util.List.of()), "ERR unknown command '?'");
        byte[] weird = {0, 1, ' '};
        TestRedis.assertError(
                exec.execute(java.util.List.of(weird)),
                "ERR unknown command '?'");
        TestRedis.assertSimple(exec.execute(TestRedis.cmd("PING")), "PONG");
    }
}
