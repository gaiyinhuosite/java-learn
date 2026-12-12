package io.github.gaiyinhuosite.redis;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/**
 * Redis commands. Mutating calls are appended to the AOF after the memory write, except while an
 * AOF is being replayed. Relative expirations are rewritten to {@code PEXPIREAT} so a restart does
 * not extend the deadline.
 */
final class CommandExecutor {

    static final String WRONG_TYPE = "WRONGTYPE Operation against a key holding the wrong kind of value";
    static final String NOT_INTEGER = "ERR value is not an integer or out of range";
    static final String SYNTAX = "ERR syntax error";
    static final String BAD_EXPIRE = "ERR invalid expire time";

    private final RedisStore store;
    private final AofLog aof;
    private IntSupplier clients = () -> 0;
    private long commands;
    private boolean loading;
    private boolean quit;

    CommandExecutor(RedisStore store, AofLog aof) {
        this.store = store;
        this.aof = aof;
    }

    void bindClients(IntSupplier clients) {
        this.clients = clients;
    }

    long commandsProcessed() {
        return commands;
    }

    boolean quitRequested() {
        return quit;
    }

    RespValue execute(List<byte[]> args) {
        return dispatch(args, true);
    }

    void replay(List<byte[]> args) throws IOException {
        loading = true;
        try {
            RespValue reply = dispatch(args, false);
            if (reply.kind() == RespValue.Kind.ERROR) {
                throw new IOException(reply.text());
            }
        } finally {
            loading = false;
        }
    }

    private RespValue dispatch(List<byte[]> args, boolean count) {
        quit = false;
        if (count) {
            commands++;
        }
        if (args.isEmpty()) {
            return unknown("?");
        }
        String name = RedisBytes.latin1(args.get(0)).toUpperCase(Locale.ROOT);
        return switch (name) {
            case "PING" -> ping(args);
            case "ECHO" -> echo(args);
            case "QUIT" -> quit(args);
            case "INFO" -> info(args);
            case "SET" -> set(args);
            case "GET" -> get(args);
            case "DEL" -> del(args);
            case "EXISTS" -> exists(args);
            case "INCR" -> incr(args, 1L, "incr");
            case "DECR" -> incr(args, -1L, "decr");
            case "EXPIRE" -> expire(args, false);
            case "PEXPIRE" -> expire(args, true);
            case "PEXPIREAT" -> pexpireAt(args);
            case "TTL" -> ttl(args, false);
            case "PTTL" -> ttl(args, true);
            case "PERSIST" -> persistKey(args);
            case "LPUSH" -> push(args, true);
            case "RPUSH" -> push(args, false);
            case "LPOP" -> pop(args, true);
            case "RPOP" -> pop(args, false);
            case "LRANGE" -> lrange(args);
            case "LLEN" -> llen(args);
            case "HSET" -> hset(args);
            case "HGET" -> hget(args);
            case "HDEL" -> hdel(args);
            case "HGETALL" -> hgetall(args);
            default -> unknown(safe(name));
        };
    }

    private RespValue ping(List<byte[]> args) {
        if (args.size() == 1) {
            return RespValue.simple("PONG");
        }
        if (args.size() == 2) {
            return RespValue.bulk(args.get(1));
        }
        return arity("ping");
    }

    private RespValue echo(List<byte[]> args) {
        if (args.size() != 2) {
            return arity("echo");
        }
        return RespValue.bulk(args.get(1));
    }

    private RespValue quit(List<byte[]> args) {
        if (args.size() != 1) {
            return arity("quit");
        }
        quit = true;
        return RespValue.simple("OK");
    }

    private RespValue info(List<byte[]> args) {
        if (args.size() != 1) {
            return arity("info");
        }
        String text = "# Server\r\n"
                + "redis_version:1.0.0\r\n"
                + "# Clients\r\n"
                + "connected_clients:" + clients.getAsInt() + "\r\n"
                + "# Stats\r\n"
                + "total_commands_processed:" + commands + "\r\n"
                + "# Keyspace\r\n"
                + "keys:" + store.keyCount() + "\r\n";
        return RespValue.bulk(RedisBytes.ascii(text));
    }

    private RespValue set(List<byte[]> args) {
        if (args.size() < 3) {
            return arity("set");
        }
        Long ttlMillis = null;
        int existence = 0;
        int index = 3;
        while (index < args.size()) {
            String option = RedisBytes.latin1(args.get(index)).toUpperCase(Locale.ROOT);
            if ("NX".equals(option) || "XX".equals(option)) {
                int flag = "NX".equals(option) ? 1 : 2;
                if (existence != 0) {
                    return syntax();
                }
                existence = flag;
                index++;
                continue;
            }
            if (!"EX".equals(option) && !"PX".equals(option)) {
                return syntax();
            }
            if (ttlMillis != null || index + 1 >= args.size()) {
                return syntax();
            }
            long raw;
            try {
                raw = RedisNumbers.parse(args.get(index + 1));
            } catch (NumberFormatException e) {
                return notInteger();
            }
            if (raw <= 0) {
                return badExpire();
            }
            if ("EX".equals(option)) {
                if (raw > Long.MAX_VALUE / 1000L) {
                    return badExpire();
                }
                ttlMillis = raw * 1000L;
            } else {
                ttlMillis = raw;
            }
            index += 2;
        }
        ByteSeq key = ByteSeq.copyOf(args.get(1));
        if (existence == 1 && store.exists(key)) {
            return RespValue.nullBulk();
        }
        if (existence == 2 && !store.exists(key)) {
            return RespValue.nullBulk();
        }
        long when = -1L;
        if (ttlMillis != null) {
            try {
                when = Math.addExact(store.clockMillis(), ttlMillis);
            } catch (ArithmeticException e) {
                return badExpire();
            }
        }
        byte[] value = args.get(2);
        store.set(key, value, when);
        byte[][] setCommand = new byte[][] {RedisBytes.ascii("SET"), args.get(1), value};
        if (when < 0) {
            persist(setCommand);
        } else {
            byte[][] expireCommand = new byte[][] {
                RedisBytes.ascii("PEXPIREAT"), args.get(1), RedisBytes.ascii(Long.toString(when))
            };
            persistTwo(setCommand, expireCommand);
        }
        return RespValue.simple("OK");
    }

    private RespValue get(List<byte[]> args) {
        if (args.size() != 2) {
            return arity("get");
        }
        return guard(() -> {
            byte[] value = store.get(ByteSeq.copyOf(args.get(1)));
            if (value == null) {
                return RespValue.nullBulk();
            }
            return RespValue.bulk(value);
        });
    }

    private RespValue del(List<byte[]> args) {
        if (args.size() < 2) {
            return arity("del");
        }
        List<byte[]> deleted = new ArrayList<>();
        for (int i = 1; i < args.size(); i++) {
            if (store.delete(ByteSeq.copyOf(args.get(i)))) {
                deleted.add(args.get(i));
            }
        }
        if (!deleted.isEmpty()) {
            byte[][] command = new byte[deleted.size() + 1][];
            command[0] = RedisBytes.ascii("DEL");
            for (int i = 0; i < deleted.size(); i++) {
                command[i + 1] = deleted.get(i);
            }
            persist(command);
        }
        return RespValue.integer(deleted.size());
    }

    private RespValue exists(List<byte[]> args) {
        if (args.size() < 2) {
            return arity("exists");
        }
        int found = 0;
        for (int i = 1; i < args.size(); i++) {
            if (store.exists(ByteSeq.copyOf(args.get(i)))) {
                found++;
            }
        }
        return RespValue.integer(found);
    }

    private RespValue incr(List<byte[]> args, long delta, String command) {
        if (args.size() != 2) {
            return arity(command);
        }
        return guard(() -> {
            long next = store.incrBy(ByteSeq.copyOf(args.get(1)), delta);
            persistArgs(args);
            return RespValue.integer(next);
        });
    }

    private RespValue expire(List<byte[]> args, boolean millis) {
        String command = millis ? "pexpire" : "expire";
        if (args.size() != 3) {
            return arity(command);
        }
        long raw;
        try {
            raw = RedisNumbers.parse(args.get(2));
        } catch (NumberFormatException e) {
            return notInteger();
        }
        if (raw < 0) {
            return badExpire();
        }
        long ttl = raw;
        if (!millis) {
            if (raw > Long.MAX_VALUE / 1000L) {
                return badExpire();
            }
            ttl = raw * 1000L;
        }
        ByteSeq key = ByteSeq.copyOf(args.get(1));
        if (ttl == 0) {
            boolean removed = store.delete(key);
            if (removed) {
                persist(new byte[][] {RedisBytes.ascii("DEL"), args.get(1)});
            }
            return RespValue.integer(removed ? 1 : 0);
        }
        long when;
        try {
            when = Math.addExact(store.clockMillis(), ttl);
        } catch (ArithmeticException e) {
            return badExpire();
        }
        int updated = store.pexpireAt(key, when);
        if (updated == 1) {
            persist(new byte[][] {
                RedisBytes.ascii("PEXPIREAT"), args.get(1), RedisBytes.ascii(Long.toString(when))
            });
        }
        return RespValue.integer(updated);
    }

    private RespValue pexpireAt(List<byte[]> args) {
        if (args.size() != 3) {
            return arity("pexpireat");
        }
        long when;
        try {
            when = RedisNumbers.parse(args.get(2));
        } catch (NumberFormatException e) {
            return notInteger();
        }
        int updated = store.pexpireAt(ByteSeq.copyOf(args.get(1)), when);
        if (updated == 1) {
            persistArgs(args);
        }
        return RespValue.integer(updated);
    }

    private RespValue ttl(List<byte[]> args, boolean millis) {
        if (args.size() != 2) {
            return arity(millis ? "pttl" : "ttl");
        }
        long remain = store.ttlMillis(ByteSeq.copyOf(args.get(1)));
        if (remain < 0 || millis) {
            return RespValue.integer(remain);
        }
        if (remain > Long.MAX_VALUE - 500) {
            return RespValue.integer(Long.MAX_VALUE / 1000);
        }
        return RespValue.integer((remain + 500) / 1000);
    }

    private RespValue persistKey(List<byte[]> args) {
        if (args.size() != 2) {
            return arity("persist");
        }
        if (!store.persist(ByteSeq.copyOf(args.get(1)))) {
            return RespValue.integer(0);
        }
        persistArgs(args);
        return RespValue.integer(1);
    }

    private RespValue push(List<byte[]> args, boolean left) {
        if (args.size() < 3) {
            return arity(left ? "lpush" : "rpush");
        }
        List<byte[]> values = args.subList(2, args.size());
        return guard(() -> {
            ByteSeq key = ByteSeq.copyOf(args.get(1));
            int length = left ? store.lpush(key, values) : store.rpush(key, values);
            persistArgs(args);
            return RespValue.integer(length);
        });
    }

    private RespValue pop(List<byte[]> args, boolean left) {
        if (args.size() != 2) {
            return arity(left ? "lpop" : "rpop");
        }
        return guard(() -> {
            ByteSeq key = ByteSeq.copyOf(args.get(1));
            byte[] value = left ? store.lpop(key) : store.rpop(key);
            if (value == null) {
                return RespValue.nullBulk();
            }
            persistArgs(args);
            return RespValue.bulk(value);
        });
    }

    private RespValue lrange(List<byte[]> args) {
        if (args.size() != 4) {
            return arity("lrange");
        }
        long start;
        long stop;
        try {
            start = RedisNumbers.parse(args.get(2));
            stop = RedisNumbers.parse(args.get(3));
        } catch (NumberFormatException e) {
            return notInteger();
        }
        return guard(() -> {
            List<byte[]> items = store.lrange(ByteSeq.copyOf(args.get(1)), start, stop);
            return bulkArray(items);
        });
    }

    private RespValue llen(List<byte[]> args) {
        if (args.size() != 2) {
            return arity("llen");
        }
        return guard(() -> RespValue.integer(store.llen(ByteSeq.copyOf(args.get(1)))));
    }

    private RespValue hset(List<byte[]> args) {
        if (args.size() < 4 || args.size() % 2 != 0) {
            return arity("hset");
        }
        List<byte[]> pairs = args.subList(2, args.size());
        return guard(() -> {
            int added = store.hset(ByteSeq.copyOf(args.get(1)), pairs);
            persistArgs(args);
            return RespValue.integer(added);
        });
    }

    private RespValue hget(List<byte[]> args) {
        if (args.size() != 3) {
            return arity("hget");
        }
        return guard(() -> {
            byte[] value = store.hget(ByteSeq.copyOf(args.get(1)), args.get(2));
            if (value == null) {
                return RespValue.nullBulk();
            }
            return RespValue.bulk(value);
        });
    }

    private RespValue hdel(List<byte[]> args) {
        if (args.size() < 3) {
            return arity("hdel");
        }
        List<byte[]> fields = args.subList(2, args.size());
        return guard(() -> {
            int removed = store.hdel(ByteSeq.copyOf(args.get(1)), fields);
            if (removed > 0) {
                persistArgs(args);
            }
            return RespValue.integer(removed);
        });
    }

    private RespValue hgetall(List<byte[]> args) {
        if (args.size() != 2) {
            return arity("hgetall");
        }
        return guard(() -> bulkArray(store.hgetall(ByteSeq.copyOf(args.get(1)))));
    }

    private static RespValue bulkArray(List<byte[]> items) {
        List<RespValue> parts = new ArrayList<>(items.size());
        for (byte[] item : items) {
            parts.add(RespValue.bulk(item));
        }
        return RespValue.array(parts);
    }

    private RespValue guard(Supplier<RespValue> action) {
        try {
            return action.get();
        } catch (WrongTypeException ex) {
            return RespValue.error(WRONG_TYPE);
        } catch (NotIntegerException ex) {
            return RespValue.error(NOT_INTEGER);
        }
    }

    private void persistArgs(List<byte[]> args) {
        persist(args.toArray(byte[][]::new));
    }

    private void persist(byte[][] command) {
        if (aof == null || loading) {
            return;
        }
        append(RespValue.command(command));
    }

    private void persistTwo(byte[][] first, byte[][] second) {
        if (aof == null || loading) {
            return;
        }
        byte[] left = RespValue.command(first);
        byte[] right = RespValue.command(second);
        byte[] both = Arrays.copyOf(left, left.length + right.length);
        System.arraycopy(right, 0, both, left.length, right.length);
        append(both);
    }

    private void append(byte[] payload) {
        try {
            aof.append(payload);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static RespValue arity(String command) {
        return RespValue.error("ERR wrong number of arguments for '" + command + "' command");
    }

    private static RespValue unknown(String token) {
        return RespValue.error("ERR unknown command '" + token + "'");
    }

    private static RespValue syntax() {
        return RespValue.error(SYNTAX);
    }

    private static RespValue notInteger() {
        return RespValue.error(NOT_INTEGER);
    }

    private static RespValue badExpire() {
        return RespValue.error(BAD_EXPIRE);
    }

    private static String safe(String name) {
        if (name.isEmpty() || name.length() > 32) {
            return "?";
        }
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            boolean letter = c >= 'A' && c <= 'Z';
            boolean digit = c >= '0' && c <= '9';
            if (!letter && !digit) {
                return "?";
            }
        }
        return name;
    }
}
