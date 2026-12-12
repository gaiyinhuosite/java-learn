package io.github.gaiyinhuosite.redis;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.function.IntUnaryOperator;

/**
 * In-memory Redis dictionary. Not thread-safe: the server runs every command and the active-expire
 * pass on one event-loop thread.
 *
 * <p>A key past its deadline stays in the map until something touches it (passive) or
 * {@link #activeExpire()} samples it. {@link #keyCount()} is the dictionary size, including keys
 * that are logically expired but not yet removed. That matches Redis {@code INFO} keyspace.
 *
 * <p>Empty lists and empty hashes are removed, so {@code EXISTS} agrees with {@code LLEN} / field
 * counts. {@code SET} replaces any type and drops the previous TTL unless the call passes a new
 * deadline. {@code INCR} and list/hash updates keep the deadline.
 */
final class RedisStore {

    private static final int MAX_EXPIRE_CYCLES = 16;

    private final Clock clock;
    private final int sampleSize;
    private final Map<ByteSeq, Entry> entries = new HashMap<>();
    private final ArrayList<ByteSeq> expiring = new ArrayList<>();
    private final Random random = new Random();

    private IntUnaryOperator sampler;
    private int lastCycles;

    RedisStore(Clock clock, int sampleSize) {
        this.clock = Objects.requireNonNull(clock, "clock");
        if (sampleSize < 1) {
            throw new IllegalArgumentException("sampleSize");
        }
        this.sampleSize = sampleSize;
    }

    int keyCount() {
        return entries.size();
    }

    long clockMillis() {
        return clock.millis();
    }

    int lastActiveExpireCycles() {
        return lastCycles;
    }

    /** Test hook. {@code null} restores uniform sampling. The operator receives the list size. */
    void setSampler(IntUnaryOperator sampler) {
        this.sampler = sampler;
    }

    /**
     * Redis-style active expiry. Each cycle samples up to {@code sampleSize} keys that have a
     * deadline. The pass repeats, up to 16 cycles, while at least a quarter of the sample is
     * expired. Below that it stops, so a dictionary of live keys is not scanned forever.
     */
    void activeExpire() {
        int cycles = 0;
        for (int cycle = 0; cycle < MAX_EXPIRE_CYCLES && !expiring.isEmpty(); cycle++) {
            cycles++;
            int picks = Math.min(sampleSize, expiring.size());
            int expired = 0;
            int attempts = 0;
            while (attempts < picks && !expiring.isEmpty()) {
                int index = nextIndex(expiring.size());
                ByteSeq key = expiring.get(index);
                Entry entry = entries.get(key);
                attempts++;
                if (entry == null || entry.expireAt < 0) {
                    detachIndex(index);
                    continue;
                }
                if (entry.expireAt <= clock.millis()) {
                    remove(key, entry);
                    expired++;
                }
            }
            if (attempts == 0 || expired * 4 < attempts) {
                break;
            }
        }
        lastCycles = cycles;
    }

    boolean exists(ByteSeq key) {
        return live(key) != null;
    }

    boolean delete(ByteSeq key) {
        Entry entry = live(key);
        if (entry == null) {
            return false;
        }
        remove(key, entry);
        return true;
    }

    byte[] get(ByteSeq key) {
        Entry entry = live(key);
        if (entry == null) {
            return null;
        }
        if (entry.type != Type.STRING) {
            throw new WrongTypeException();
        }
        return entry.string;
    }

    /** {@code expireAt < 0} means no deadline. Any previous type and deadline are replaced. */
    void set(ByteSeq key, byte[] value, long expireAt) {
        Entry fresh = Entry.string(value);
        Entry previous = entries.put(key, fresh);
        if (previous != null) {
            untrack(previous);
        }
        if (expireAt >= 0) {
            fresh.expireAt = expireAt;
            track(key, fresh);
        }
    }

    long incrBy(ByteSeq key, long delta) {
        Entry entry = live(key);
        if (entry == null) {
            set(key, RedisBytes.ascii(Long.toString(delta)), -1L);
            return delta;
        }
        if (entry.type != Type.STRING) {
            throw new WrongTypeException();
        }
        long current;
        try {
            current = RedisNumbers.parse(entry.string);
        } catch (NumberFormatException e) {
            throw new NotIntegerException();
        }
        long next;
        try {
            next = Math.addExact(current, delta);
        } catch (ArithmeticException e) {
            throw new NotIntegerException();
        }
        entry.string = RedisBytes.ascii(Long.toString(next));
        return next;
    }

    /**
     * Remaining milliseconds, {@code -1} when the key has no deadline, {@code -2} when it is
     * missing. A deadline that has already passed deletes the key and returns {@code -2}.
     */
    long ttlMillis(ByteSeq key) {
        Entry entry = entries.get(key);
        if (entry == null) {
            return -2L;
        }
        if (entry.expireAt < 0) {
            return -1L;
        }
        long remain = entry.expireAt - clock.millis();
        if (remain <= 0) {
            remove(key, entry);
            return -2L;
        }
        return remain;
    }

    boolean persist(ByteSeq key) {
        Entry entry = live(key);
        if (entry == null || entry.expireAt < 0) {
            return false;
        }
        untrack(entry);
        entry.expireAt = -1L;
        return true;
    }

    /** @return 1 when a live key was updated or deleted, 0 when the key is missing */
    int pexpireAt(ByteSeq key, long when) {
        Entry entry = live(key);
        if (entry == null) {
            return 0;
        }
        if (when <= clock.millis()) {
            remove(key, entry);
            return 1;
        }
        entry.expireAt = when;
        track(key, entry);
        return 1;
    }

    int lpush(ByteSeq key, List<byte[]> values) {
        Entry entry = list(key);
        for (byte[] value : values) {
            entry.list.addFirst(value);
        }
        return entry.list.size();
    }

    int rpush(ByteSeq key, List<byte[]> values) {
        Entry entry = list(key);
        for (byte[] value : values) {
            entry.list.addLast(value);
        }
        return entry.list.size();
    }

    byte[] lpop(ByteSeq key) {
        return pop(key, true);
    }

    byte[] rpop(ByteSeq key) {
        return pop(key, false);
    }

    int llen(ByteSeq key) {
        Entry entry = live(key);
        if (entry == null) {
            return 0;
        }
        if (entry.type != Type.LIST) {
            throw new WrongTypeException();
        }
        return entry.list.size();
    }

    List<byte[]> lrange(ByteSeq key, long start, long stop) {
        Entry entry = live(key);
        if (entry == null) {
            return List.of();
        }
        if (entry.type != Type.LIST) {
            throw new WrongTypeException();
        }
        int size = entry.list.size();
        int from = normalize(start, size);
        int to = normalize(stop, size);
        if (from < 0) {
            from = 0;
        }
        if (from > to || from >= size) {
            return List.of();
        }
        if (to >= size) {
            to = size - 1;
        }
        byte[][] items = entry.list.toArray(byte[][]::new);
        return Arrays.asList(Arrays.copyOfRange(items, from, to + 1));
    }

    int hset(ByteSeq key, List<byte[]> pairs) {
        Entry entry = hash(key);
        int added = 0;
        for (int i = 0; i + 1 < pairs.size(); i += 2) {
            ByteSeq field = ByteSeq.copyOf(pairs.get(i));
            if (entry.hash.put(field, pairs.get(i + 1)) == null) {
                added++;
            }
        }
        return added;
    }

    byte[] hget(ByteSeq key, byte[] field) {
        Entry entry = live(key);
        if (entry == null) {
            return null;
        }
        if (entry.type != Type.HASH) {
            throw new WrongTypeException();
        }
        return entry.hash.get(ByteSeq.copyOf(field));
    }

    int hdel(ByteSeq key, List<byte[]> fields) {
        Entry entry = live(key);
        if (entry == null) {
            return 0;
        }
        if (entry.type != Type.HASH) {
            throw new WrongTypeException();
        }
        int removed = 0;
        for (byte[] field : fields) {
            if (entry.hash.remove(ByteSeq.copyOf(field)) != null) {
                removed++;
            }
        }
        if (entry.hash.isEmpty()) {
            remove(key, entry);
        }
        return removed;
    }

    List<byte[]> hgetall(ByteSeq key) {
        Entry entry = live(key);
        if (entry == null) {
            return List.of();
        }
        if (entry.type != Type.HASH) {
            throw new WrongTypeException();
        }
        List<byte[]> flat = new ArrayList<>(entry.hash.size() * 2);
        for (Map.Entry<ByteSeq, byte[]> field : entry.hash.entrySet()) {
            flat.add(field.getKey().bytes());
            flat.add(field.getValue());
        }
        return flat;
    }

    private byte[] pop(ByteSeq key, boolean left) {
        Entry entry = live(key);
        if (entry == null) {
            return null;
        }
        if (entry.type != Type.LIST) {
            throw new WrongTypeException();
        }
        byte[] value = left ? entry.list.pollFirst() : entry.list.pollLast();
        if (entry.list.isEmpty()) {
            remove(key, entry);
        }
        return value;
    }

    private Entry list(ByteSeq key) {
        Entry entry = live(key);
        if (entry == null) {
            Entry created = Entry.list();
            entries.put(key, created);
            return created;
        }
        if (entry.type != Type.LIST) {
            throw new WrongTypeException();
        }
        return entry;
    }

    private Entry hash(ByteSeq key) {
        Entry entry = live(key);
        if (entry == null) {
            Entry created = Entry.hash();
            entries.put(key, created);
            return created;
        }
        if (entry.type != Type.HASH) {
            throw new WrongTypeException();
        }
        return entry;
    }

    private Entry live(ByteSeq key) {
        Entry entry = entries.get(key);
        if (entry == null) {
            return null;
        }
        if (entry.expireAt >= 0 && entry.expireAt <= clock.millis()) {
            remove(key, entry);
            return null;
        }
        return entry;
    }

    private void remove(ByteSeq key, Entry entry) {
        entries.remove(key);
        untrack(entry);
    }

    private void track(ByteSeq key, Entry entry) {
        if (entry.expireIndex >= 0) {
            return;
        }
        entry.expireIndex = expiring.size();
        expiring.add(key);
    }

    private void untrack(Entry entry) {
        int index = entry.expireIndex;
        if (index < 0) {
            return;
        }
        detachIndex(index);
        entry.expireIndex = -1;
    }

    private void detachIndex(int index) {
        int last = expiring.size() - 1;
        ByteSeq tail = expiring.remove(last);
        if (index != last) {
            expiring.set(index, tail);
            Entry moved = entries.get(tail);
            if (moved != null && moved.expireIndex == last) {
                moved.expireIndex = index;
            }
        }
    }

    private int nextIndex(int size) {
        IntUnaryOperator chosen = sampler;
        if (chosen == null) {
            return random.nextInt(size);
        }
        return chosen.applyAsInt(size);
    }

    private static int normalize(long index, int size) {
        if (index < 0) {
            long shifted = index + size;
            if (shifted < Integer.MIN_VALUE) {
                return Integer.MIN_VALUE;
            }
            if (shifted > Integer.MAX_VALUE) {
                return Integer.MAX_VALUE;
            }
            return (int) shifted;
        }
        if (index > Integer.MAX_VALUE) {
            return Integer.MAX_VALUE;
        }
        return (int) index;
    }

    private enum Type {
        STRING,
        LIST,
        HASH
    }

    private static final class Entry {
        private final Type type;
        private byte[] string;
        private ArrayDeque<byte[]> list;
        private LinkedHashMap<ByteSeq, byte[]> hash;
        private long expireAt = -1L;
        private int expireIndex = -1;

        private Entry(Type type) {
            this.type = type;
        }

        static Entry string(byte[] value) {
            Entry entry = new Entry(Type.STRING);
            entry.string = value;
            return entry;
        }

        static Entry list() {
            Entry entry = new Entry(Type.LIST);
            entry.list = new ArrayDeque<>();
            return entry;
        }

        static Entry hash() {
            Entry entry = new Entry(Type.HASH);
            entry.hash = new LinkedHashMap<>();
            return entry;
        }
    }
}
