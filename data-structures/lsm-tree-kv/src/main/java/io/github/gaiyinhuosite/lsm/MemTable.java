package io.github.gaiyinhuosite.lsm;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.NoSuchElementException;
import java.util.TreeMap;

/** In-memory ordered map. One row per key; a later sequence replaces an earlier one. */
final class MemTable {

    private final TreeMap<Key, Value> map = new TreeMap<>();
    private long bytes;

    boolean isEmpty() {
        return map.isEmpty();
    }

    long approximateBytes() {
        return bytes;
    }

    Value get(byte[] key) {
        return map.get(new Key(key));
    }

    void apply(long sequence, byte[] key, byte[] value) {
        Key storedKey = new Key(Arrays.copyOf(key, key.length));
        Value existing = map.get(storedKey);
        if (existing != null && existing.sequence >= sequence) {
            return;
        }
        byte[] storedValue = value == null ? null : Arrays.copyOf(value, value.length);
        if (existing != null) {
            bytes -= weight(key.length, existing.value);
        }
        // Equal keys keep the key object already in the map; the new wrapper is discarded.
        map.put(storedKey, new Value(sequence, storedValue));
        bytes += weight(key.length, storedValue);
    }

    void clear() {
        map.clear();
        bytes = 0L;
    }

    List<SstEntry> snapshot() {
        List<SstEntry> entries = new ArrayList<>(map.size());
        for (Map.Entry<Key, Value> entry : map.entrySet()) {
            byte[] value = entry.getValue().value;
            entries.add(new SstEntry(
                    entry.getKey().bytes,
                    entry.getValue().sequence,
                    value == null ? null : value));
        }
        return entries;
    }

    VersionMerge.ScanCursor cursor(byte[] fromInclusive, byte[] toExclusive) {
        return new Cursor(fromInclusive, toExclusive);
    }

    private static long weight(int keyLength, byte[] value) {
        return keyLength + (value == null ? 0 : value.length) + 32L;
    }

    static final class Value {
        final long sequence;
        final byte[] value;

        Value(long sequence, byte[] value) {
            this.sequence = sequence;
            this.value = value;
        }
    }

    private final class Cursor implements VersionMerge.ScanCursor {
        private final byte[] toExclusive;
        private final Iterator<Map.Entry<Key, Value>> iterator;
        private byte[] key;
        private long sequence;
        private byte[] value;
        private boolean positioned;

        Cursor(byte[] fromInclusive, byte[] toExclusive) {
            this.toExclusive = toExclusive == null ? null : Arrays.copyOf(toExclusive, toExclusive.length);
            NavigableMap<Key, Value> view = map;
            if (fromInclusive != null) {
                byte[] bound = Arrays.copyOf(fromInclusive, fromInclusive.length);
                view = map.tailMap(new Key(bound), true);
            }
            this.iterator = view.entrySet().iterator();
            step();
        }

        @Override
        public boolean valid() {
            return positioned;
        }

        @Override
        public byte[] key() {
            return key;
        }

        @Override
        public long sequence() {
            return sequence;
        }

        @Override
        public byte[] value() {
            return value;
        }

        @Override
        public void next() {
            if (!positioned) {
                throw new NoSuchElementException();
            }
            step();
        }

        private void step() {
            positioned = false;
            if (!iterator.hasNext()) {
                return;
            }
            Map.Entry<Key, Value> entry = iterator.next();
            if (toExclusive != null && Bytes.compare(entry.getKey().bytes, toExclusive) >= 0) {
                return;
            }
            key = entry.getKey().bytes;
            sequence = entry.getValue().sequence;
            value = entry.getValue().value;
            positioned = true;
        }
    }

    /**
     * Map key. {@link TreeMap} uses {@link #compareTo} for identity, and that order matches
     * {@link #equals}.
     */
    private static final class Key implements Comparable<Key> {
        private final byte[] bytes;

        Key(byte[] bytes) {
            this.bytes = bytes;
        }

        @Override
        public int compareTo(Key other) {
            return Bytes.compare(bytes, other.bytes);
        }

        @Override
        public boolean equals(Object obj) {
            return obj instanceof Key other && Arrays.equals(bytes, other.bytes);
        }

        @Override
        public int hashCode() {
            return Arrays.hashCode(bytes);
        }
    }
}
