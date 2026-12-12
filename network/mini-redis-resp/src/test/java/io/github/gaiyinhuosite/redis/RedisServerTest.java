package io.github.gaiyinhuosite.redis;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.EOFException;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

@Timeout(value = 30, unit = TimeUnit.SECONDS)
class RedisServerTest {

    @TempDir
    Path dir;

    private final List<RedisServer> servers = new ArrayList<>();
    private final List<RespClient> clients = new ArrayList<>();
    private final List<ExecutorService> pools = new ArrayList<>();

    @AfterEach
    void tearDown() {
        for (RespClient client : clients) {
            try {
                client.close();
            } catch (IOException ignored) {
                // already closed
            }
        }
        for (ExecutorService pool : pools) {
            pool.shutdownNow();
        }
        for (RedisServer server : servers) {
            server.close();
        }
    }

    @Test
    void pingEchoSetGetAndBinaryPayload() throws Exception {
        RedisServer server = start(config().build());
        RespClient client = connect(server);
        TestRedis.assertSimple(client.call("PING"), "PONG");
        TestRedis.assertBulk(client.call("Echo", "hi"), "hi");
        TestRedis.assertSimple(client.call("set", "Key", "v"), "OK");
        TestRedis.assertBulk(client.call("GET", "Key"), "v");
        TestRedis.assertNullBulk(client.call("GET", "key"));
        byte[] key = {0, 1, (byte) 255};
        byte[] value = {9, 0, (byte) 255};
        TestRedis.assertSimple(client.call(TestRedis.ascii("SET"), key, value), "OK");
        TestRedis.assertBulk(client.call(TestRedis.ascii("GET"), key), value);
    }

    @Test
    void pipelineAndASplitCommand() throws Exception {
        RedisServer server = start(config().build());
        RespClient client = connect(server);
        byte[] ping = RespValue.command(TestRedis.ascii("PING"));
        byte[] echo = RespValue.command(TestRedis.ascii("ECHO"), TestRedis.ascii("hi"));
        byte[] missing = RespValue.command(TestRedis.ascii("GET"), TestRedis.ascii("missing"));
        client.writeRaw(concat(ping, echo, missing));
        TestRedis.assertSimple(client.read(), "PONG");
        TestRedis.assertBulk(client.read(), "hi");
        TestRedis.assertNullBulk(client.read());

        byte[] again = RespValue.command(TestRedis.ascii("PING"));
        client.writeRaw(Arrays.copyOf(again, again.length - 1));
        client.setTimeoutMillis(400);
        assertThrows(SocketTimeoutException.class, client::read);
        client.setTimeoutMillis(2000);
        client.writeRaw(new byte[] {again[again.length - 1]});
        TestRedis.assertSimple(client.read(), "PONG");
    }

    @Test
    void oneByteWritesStillAssembleOneCommand() throws Exception {
        RedisServer server = start(config().build());
        RespClient client = connect(server);
        byte[] request = RespValue.command(TestRedis.ascii("ECHO"), TestRedis.ascii("byte"));
        for (byte piece : request) {
            client.writeRaw(new byte[] {piece});
        }
        TestRedis.assertBulk(client.read(), "byte");
    }

    @Test
    void wrongTypeDoesNotDropTheConnection() throws Exception {
        RedisServer server = start(config().build());
        RespClient client = connect(server);
        TestRedis.assertInt(client.call("LPUSH", "k", "a"), 1);
        TestRedis.assertError(client.call("GET", "k"), CommandExecutor.WRONG_TYPE);
        TestRedis.assertError(client.call("NOPE"), "ERR unknown command 'NOPE'");
        TestRedis.assertSimple(client.call("PING"), "PONG");
    }

    @Test
    void quitRepliesAndCloses() throws Exception {
        RedisServer server = start(config().build());
        RespClient client = connect(server);
        TestRedis.assertSimple(client.call("QUIT"), "OK");
        assertThrows(EOFException.class, client::read);
    }

    @Test
    void oversizedBulkIsAProtocolErrorAndCloses() throws Exception {
        RedisServer server = start(config().maxBulkBytes(8).build());
        RespClient client = connect(server);
        client.writeRaw(RespValue.command(TestRedis.ascii("ECHO"), new byte[9]));
        TestRedis.assertError(client.read(), RedisServer.PROTOCOL_ERROR);
        assertThrows(EOFException.class, client::read);
    }

    @Test
    void infoReportsClientsCommandsAndKeys() throws Exception {
        RedisServer server = start(config().build());
        RespClient first = connect(server);
        RespClient second = connect(server);
        first.call("PING");
        second.call("PING");
        Map<String, String> info = TestRedis.infoFields(first.call("INFO"));
        assertEquals("2", info.get("connected_clients"));
        assertEquals("3", info.get("total_commands_processed"));
        assertEquals("0", info.get("keys"));
        second.close();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        String clientsLeft = "2";
        while (System.nanoTime() < deadline) {
            clientsLeft = TestRedis.infoFields(first.call("INFO")).get("connected_clients");
            if ("1".equals(clientsLeft)) {
                break;
            }
            Thread.sleep(10);
        }
        assertEquals("1", clientsLeft);
    }

    @Test
    void passiveExpiryWaitsForAReadWhenActiveExpiryIsOff() throws Exception {
        MutableClock clock = new MutableClock();
        RedisServer server = start(config().clock(clock).activeExpire(false).build());
        RespClient client = connect(server);
        TestRedis.assertSimple(client.call("SET", "k", "v", "PX", "5000"), "OK");
        assertEquals("1", TestRedis.infoFields(client.call("INFO")).get("keys"));
        clock.advance(5000);
        assertEquals("1", TestRedis.infoFields(client.call("INFO")).get("keys"));
        TestRedis.assertNullBulk(client.call("GET", "k"));
        assertEquals("0", TestRedis.infoFields(client.call("INFO")).get("keys"));
    }

    @Test
    void activeExpiryRemovesKeysWithoutARead() throws Exception {
        MutableClock clock = new MutableClock();
        RedisServer server = start(config().clock(clock).build());
        RespClient client = connect(server);
        TestRedis.assertSimple(client.call("SET", "k", "v", "PX", "5000"), "OK");
        assertEquals("1", TestRedis.infoFields(client.call("INFO")).get("keys"));
        clock.advance(5000);
        assertEquals("0", TestRedis.infoFields(client.call("INFO")).get("keys"));
        TestRedis.assertNullBulk(client.call("GET", "k"));
    }

    @Test
    void aofReplaysAbsoluteExpiryAndSurvivesATruncatedTail() throws Exception {
        Path path = dir.resolve("server.aof");
        MutableClock clock = new MutableClock(1_000_000);
        RedisServer first = start(config().clock(clock).aofPath(path).activeExpire(false).build());
        RespClient client = connect(first);
        byte[] blob = {0, (byte) 255};
        TestRedis.assertSimple(client.call(TestRedis.ascii("SET"), TestRedis.ascii("blob"), blob), "OK");
        TestRedis.assertSimple(client.call("SET", "a", "1"), "OK");
        TestRedis.assertInt(client.call("INCR", "a"), 2);
        TestRedis.assertInt(client.call("LPUSH", "list", "x", "y"), 2);
        TestRedis.assertInt(client.call("HSET", "h", "f", "v"), 1);
        TestRedis.assertSimple(client.call("SET", "temp", "soon", "PX", "5000"), "OK");
        TestRedis.assertSimple(client.call("SET", "last", "gone"), "OK");
        first.close();

        List<RespValue> saved = decode(Files.readAllBytes(path));
        assertTrue(saved.stream().anyMatch(RedisServerTest::isPexpireAt));
        String deadline = pexpireAtMillis(saved, "temp");
        assertEquals("1005000", deadline);

        RedisServer second = start(config().clock(clock).aofPath(path).activeExpire(false).build());
        RespClient restored = connect(second);
        assertEquals("1", TestRedis.infoFields(restored.call("INFO")).get("total_commands_processed"));
        TestRedis.assertBulk(restored.call("GET", "blob"), blob);
        TestRedis.assertBulk(restored.call("GET", "a"), "2");
        TestRedis.assertBulks(restored.call("LRANGE", "list", "0", "-1"), "y", "x");
        TestRedis.assertBulk(restored.call("HGET", "h", "f"), "v");
        TestRedis.assertInt(restored.call("PTTL", "temp"), 5000);
        TestRedis.assertBulk(restored.call("GET", "last"), "gone");
        clock.advance(5000);
        TestRedis.assertNullBulk(restored.call("GET", "temp"));
        second.close();

        byte[] raw = Files.readAllBytes(path);
        RespDecoder decoder = new RespDecoder();
        decoder.feed(raw, 0, raw.length);
        long previous = 0;
        long end = 0;
        int commands = 0;
        while (true) {
            RespValue value = decoder.poll();
            if (value == null) {
                break;
            }
            previous = end;
            end = decoder.consumed();
            commands++;
        }
        assertEquals(0, decoder.buffered());
        assertTrue(commands >= 2);
        int cut = (int) (previous + (end - previous) / 2);
        assertTrue(cut > previous && cut < end);
        Files.write(path, Arrays.copyOf(raw, cut));

        RedisServer third = start(config().clock(clock).aofPath(path).activeExpire(false).build());
        RespClient afterCrash = connect(third);
        TestRedis.assertBulk(afterCrash.call("GET", "a"), "2");
        TestRedis.assertBulk(afterCrash.call("HGET", "h", "f"), "v");
        TestRedis.assertNullBulk(afterCrash.call("GET", "last"));
        assertEquals(previous, Files.size(path));
        TestRedis.assertSimple(afterCrash.call("SET", "extra", "1"), "OK");
        third.close();

        RedisServer fourth = start(config().clock(clock).aofPath(path).activeExpire(false).build());
        RespClient finalClient = connect(fourth);
        TestRedis.assertBulk(finalClient.call("GET", "a"), "2");
        TestRedis.assertBulk(finalClient.call("GET", "extra"), "1");
        RespDecoder clean = new RespDecoder();
        byte[] rewritten = Files.readAllBytes(path);
        clean.feed(rewritten, 0, rewritten.length);
        while (clean.poll() != null) {
            // every record is a complete value
        }
        assertEquals(0, clean.buffered());
    }

    @Test
    void corruptAofAbortsStartup() throws Exception {
        Path path = dir.resolve("corrupt.aof");
        Files.writeString(path, "+OK\r\n");
        assertThrows(IOException.class, () -> RedisServer.start(config().aofPath(path).build()));
        assertEquals("+OK\r\n", Files.readString(path));
    }

    @Test
    void concurrentClientsSeeUniqueIncrements() throws Exception {
        RedisServer server = start(config().build());
        int threads = 8;
        int each = 25;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        pools.add(pool);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<List<Long>>> futures = new ArrayList<>();
        for (int id = 0; id < threads; id++) {
            int clientId = id;
            futures.add(pool.submit(() -> {
                start.await();
                try (RespClient client = RespClient.connect(server.port())) {
                    List<Long> got = new ArrayList<>();
                    for (int i = 0; i < each; i++) {
                        got.add(client.call("INCR", "counter").integer());
                    }
                    TestRedis.assertSimple(client.call("SET", "k" + clientId, "v" + clientId), "OK");
                    TestRedis.assertBulk(client.call("GET", "k" + clientId), "v" + clientId);
                    return got;
                }
            }));
        }
        start.countDown();
        Set<Long> seen = new HashSet<>();
        for (Future<List<Long>> future : futures) {
            seen.addAll(future.get(10, TimeUnit.SECONDS));
        }
        assertEquals(threads * each, seen.size());
        for (long value = 1; value <= threads * each; value++) {
            assertTrue(seen.contains(value), Long.toString(value));
        }
    }

    @Test
    void aSlowReaderDoesNotBlockAnotherClient() throws Exception {
        RedisServer server = start(config().sendBufferBytes(4 * 1024).build());
        byte[] big = new byte[512 * 1024];
        Arrays.fill(big, (byte) 'x');
        RespClient slow = RespClient.connect(server.port(), 4 * 1024);
        clients.add(slow);
        TestRedis.assertSimple(slow.call(TestRedis.ascii("SET"), TestRedis.ascii("k"), big), "OK");
        slow.writeRaw(RespValue.command(TestRedis.ascii("GET"), TestRedis.ascii("k")));
        RespClient other = connect(server);
        TestRedis.assertSimple(other.call("PING"), "PONG");
        slow.setTimeoutMillis(5000);
        TestRedis.assertBulk(slow.read(), big);
    }

    @Test
    void builderRejectsImpossibleLimits() {
        assertThrows(IllegalArgumentException.class, () -> RedisServerConfig.builder().port(-1).build());
        assertThrows(IllegalArgumentException.class, () -> RedisServerConfig.builder()
                .maxBulkBytes(100)
                .maxFrameBytes(80)
                .build());
    }

    private RedisServerConfig.Builder config() {
        return RedisServerConfig.builder().selectorTimeout(Duration.ofMillis(20));
    }

    private RedisServer start(RedisServerConfig built) throws IOException {
        RedisServer server = RedisServer.start(built);
        servers.add(server);
        return server;
    }

    private RespClient connect(RedisServer server) throws IOException {
        RespClient client = RespClient.connect(server.port());
        clients.add(client);
        return client;
    }

    private static byte[] concat(byte[]... parts) {
        int size = 0;
        for (byte[] part : parts) {
            size += part.length;
        }
        byte[] out = new byte[size];
        int pos = 0;
        for (byte[] part : parts) {
            System.arraycopy(part, 0, out, pos, part.length);
            pos += part.length;
        }
        return out;
    }

    private static List<RespValue> decode(byte[] raw) {
        RespDecoder decoder = new RespDecoder();
        decoder.feed(raw, 0, raw.length);
        List<RespValue> values = new ArrayList<>();
        while (true) {
            RespValue value = decoder.poll();
            if (value == null) {
                assertEquals(0, decoder.buffered());
                return values;
            }
            values.add(value);
        }
    }

    private static boolean isPexpireAt(RespValue value) {
        if (value.kind() != RespValue.Kind.ARRAY || value.elements() == null || value.elements().isEmpty()) {
            return false;
        }
        String name = new String(value.elements().get(0).bulk(), StandardCharsets.US_ASCII);
        return "PEXPIREAT".equals(name.toUpperCase(Locale.ROOT));
    }

    private static String pexpireAtMillis(List<RespValue> values, String key) {
        for (RespValue value : values) {
            if (!isPexpireAt(value)) {
                continue;
            }
            String found = new String(value.elements().get(1).bulk(), StandardCharsets.US_ASCII);
            if (key.equals(found)) {
                return new String(value.elements().get(2).bulk(), StandardCharsets.US_ASCII);
            }
        }
        throw new AssertionError("missing PEXPIREAT " + key);
    }
}
