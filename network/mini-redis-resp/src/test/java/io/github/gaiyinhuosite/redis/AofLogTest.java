package io.github.gaiyinhuosite.redis;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AofLogTest {

    @TempDir
    Path dir;

    @Test
    void truncatedTailIsDroppedAndALaterAppendStaysContiguous() throws Exception {
        Path path = dir.resolve("append.aof");
        byte[] first = RespValue.command(TestRedis.ascii("SET"), TestRedis.ascii("a"), TestRedis.ascii("1"));
        byte[] second = RespValue.command(TestRedis.ascii("INCR"), TestRedis.ascii("a"));
        try (AofLog log = AofLog.open(path, RedisServerConfig.AofSync.ALWAYS, RespLimits.defaults())) {
            log.append(first);
            log.append(second);
        }
        byte[] raw = Files.readAllBytes(path);
        assertArrayEquals(concat(first, second), raw);
        Files.write(path, java.util.Arrays.copyOf(raw, raw.length - 1));

        MutableClock clock = new MutableClock();
        RedisStore store = new RedisStore(clock, 20);
        CommandExecutor exec = new CommandExecutor(store, null);
        try (AofLog log = AofLog.open(path, RedisServerConfig.AofSync.ALWAYS, RespLimits.defaults())) {
            assertEquals(1, log.replay(exec::replay));
            log.append(RespValue.command(TestRedis.ascii("SET"), TestRedis.ascii("b"), TestRedis.ascii("2")));
        }
        TestRedis.assertBulk(exec.execute(TestRedis.cmd("GET", "a")), "1");

        List<RespValue> values = decode(Files.readAllBytes(path));
        assertEquals(2, values.size());
        assertArrayEquals(TestRedis.ascii("SET"), values.get(0).elements().get(0).bulk());
        assertArrayEquals(TestRedis.ascii("b"), values.get(1).elements().get(1).bulk());
    }

    @Test
    void aCompleteNonArrayFailsAndLeavesTheFileUntouched() throws Exception {
        Path path = dir.resolve("bad.aof");
        byte[] payload = RespValue.simple("OK").encode();
        Files.write(path, payload);
        RedisStore store = new RedisStore(new MutableClock(), 20);
        CommandExecutor exec = new CommandExecutor(store, null);
        try (AofLog log = AofLog.open(path, RedisServerConfig.AofSync.ALWAYS, RespLimits.defaults())) {
            assertThrows(java.io.IOException.class, () -> log.replay(exec::replay));
        }
        assertArrayEquals(payload, Files.readAllBytes(path));
        assertEquals(0, store.keyCount());
    }

    @Test
    void emptyFileReplaysNothing() throws Exception {
        Path path = dir.resolve("empty.aof");
        try (AofLog log = AofLog.open(path, RedisServerConfig.AofSync.NO, RespLimits.defaults())) {
            assertEquals(0, log.replay(args -> {
                throw new AssertionError("unexpected");
            }));
        }
        assertEquals(0, Files.size(path));
    }

    private static byte[] concat(byte[] left, byte[] right) {
        byte[] both = java.util.Arrays.copyOf(left, left.length + right.length);
        System.arraycopy(right, 0, both, left.length, right.length);
        return both;
    }

    private static List<RespValue> decode(byte[] raw) {
        RespDecoder decoder = new RespDecoder();
        decoder.feed(raw, 0, raw.length);
        List<RespValue> values = new ArrayList<>();
        while (true) {
            RespValue value = decoder.poll();
            if (value == null) {
                break;
            }
            values.add(value);
        }
        assertTrue(decoder.buffered() == 0);
        return values;
    }
}
