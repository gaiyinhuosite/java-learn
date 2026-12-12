package io.github.gaiyinhuosite.raft;

/**
 * Client command stored in the Raft log. {@link NoOp} is appended by a new leader so entries from
 * earlier terms can be committed; clients cannot propose one.
 */
public sealed interface Command permits Command.Put, Command.Delete, Command.NoOp {

    /** Short text used in logs and the demo transcript. */
    String text();

    /** Insert or replace a key. */
    record Put(String key, String value) implements Command {
        public Put {
            if (key == null || key.isEmpty()) {
                throw new IllegalArgumentException("key");
            }
            if (value == null) {
                throw new IllegalArgumentException("value");
            }
        }

        @Override
        public String text() {
            return "put " + key + "=" + value;
        }
    }

    /** Remove a key. Removing a missing key is a successful no-change apply. */
    record Delete(String key) implements Command {
        public Delete {
            if (key == null || key.isEmpty()) {
                throw new IllegalArgumentException("key");
            }
        }

        @Override
        public String text() {
            return "del " + key;
        }
    }

    /** Leader-elected blank entry. Applying it does not change the state machine. */
    record NoOp() implements Command {
        @Override
        public String text() {
            return "nop";
        }
    }
}
