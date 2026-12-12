package io.github.gaiyinhuosite.raft;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * In-memory map driven only by committed log entries. A restart clears it and replays the log as
 * the leader's {@code commitIndex} arrives again.
 */
public final class KvStateMachine {

    private final Map<String, String> data = new LinkedHashMap<>();

    public void apply(Command command) {
        if (command instanceof Command.Put put) {
            data.put(put.key(), put.value());
        } else if (command instanceof Command.Delete delete) {
            data.remove(delete.key());
        } else if (command instanceof Command.NoOp) {
            return;
        } else {
            throw new IllegalArgumentException("command");
        }
    }

    public String get(String key) {
        if (key == null) {
            throw new IllegalArgumentException("key");
        }
        return data.get(key);
    }

    /** Insertion-ordered snapshot. Later applies do not change the returned map. */
    public Map<String, String> snapshot() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(data));
    }

    void reset() {
        data.clear();
    }
}
