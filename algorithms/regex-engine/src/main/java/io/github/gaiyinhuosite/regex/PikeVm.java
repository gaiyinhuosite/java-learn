package io.github.gaiyinhuosite.regex;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Pike VM: one thread list, priority order, each program counter visited at most
 * once per input position. Runtime is O(|program| * |input|).
 */
final class PikeVm {

    private final Inst[] prog;
    private final int slots;

    PikeVm(Inst[] prog, int groupCount) {
        this.prog = prog;
        this.slots = (groupCount + 1) * 2;
    }

    MatchResult match(String input, boolean full) {
        int n = input.length();
        ThreadList current = new ThreadList();
        ThreadList next = new ThreadList();
        int[] matched = null;

        if (full) {
            addThread(current, 0, blankCaps(), 0, input);
        }

        for (int pos = 0; pos <= n; pos++) {
            if (!full && matched == null) {
                current.prepareForSeed();
                addThread(current, 0, blankCaps(), pos, input);
            }
            next.clear();
            boolean cut = false;
            for (int i = 0; i < current.size && !cut; i++) {
                Thread thread = current.threads.get(i);
                Inst inst = prog[thread.pc];
                switch (inst.op) {
                    case CHAR -> {
                        if (pos < n && input.charAt(pos) == inst.ch) {
                            addThread(next, thread.pc + 1, thread.caps, pos + 1, input);
                        }
                    }
                    case ANY -> {
                        if (pos < n && input.charAt(pos) != '\n') {
                            addThread(next, thread.pc + 1, thread.caps, pos + 1, input);
                        }
                    }
                    case CLASS -> {
                        if (pos < n && inst.chars.matches(input.charAt(pos))) {
                            addThread(next, thread.pc + 1, thread.caps, pos + 1, input);
                        }
                    }
                    case MATCH -> {
                        if (!full || pos == n) {
                            matched = thread.caps;
                            cut = true;
                        }
                    }
                    default -> throw new IllegalStateException("consuming step saw " + inst.op);
                }
            }
            if (full && matched != null) {
                break;
            }
            if (!full && matched != null && next.size == 0) {
                break;
            }
            ThreadList swap = current;
            current = next;
            next = swap;
        }

        if (matched == null) {
            return null;
        }
        int groups = slots / 2;
        int[] starts = new int[groups];
        int[] ends = new int[groups];
        for (int g = 0; g < groups; g++) {
            starts[g] = matched[g * 2];
            ends[g] = matched[g * 2 + 1];
        }
        return new MatchResult(input, starts, ends);
    }

    private void addThread(ThreadList list, int pc, int[] caps, int pos, String input) {
        if (list.seen(pc)) {
            return;
        }
        list.mark(pc);
        Inst inst = prog[pc];
        switch (inst.op) {
            case JMP -> addThread(list, inst.x, caps, pos, input);
            case SPLIT -> {
                addThread(list, inst.x, caps, pos, input);
                addThread(list, inst.y, caps, pos, input);
            }
            case SAVE -> {
                int[] copy = Arrays.copyOf(caps, caps.length);
                copy[inst.slot] = pos;
                addThread(list, pc + 1, copy, pos, input);
            }
            case BOL -> {
                if (pos == 0) {
                    addThread(list, pc + 1, caps, pos, input);
                }
            }
            case EOL -> {
                if (pos == input.length()) {
                    addThread(list, pc + 1, caps, pos, input);
                }
            }
            default -> list.add(new Thread(pc, caps));
        }
    }

    private int[] blankCaps() {
        int[] caps = new int[slots];
        Arrays.fill(caps, -1);
        return caps;
    }

    private static final class Thread {
        final int pc;
        final int[] caps;

        Thread(int pc, int[] caps) {
            this.pc = pc;
            this.caps = caps;
        }
    }

    private final class ThreadList {
        final List<Thread> threads = new ArrayList<>();
        final int[] marked = new int[prog.length];
        int size;
        int stamp = 1;

        void clear() {
            threads.clear();
            size = 0;
            bump();
        }

        /**
         * Keep the live threads, but allow a new start thread to enter. Live
         * program counters stay marked so an earlier start still wins.
         */
        void prepareForSeed() {
            bump();
            for (int i = 0; i < size; i++) {
                marked[threads.get(i).pc] = stamp;
            }
        }

        boolean seen(int pc) {
            return marked[pc] == stamp;
        }

        void mark(int pc) {
            marked[pc] = stamp;
        }

        void add(Thread thread) {
            threads.add(thread);
            size++;
        }

        private void bump() {
            stamp++;
            if (stamp == 0) {
                Arrays.fill(marked, 0);
                stamp = 1;
            }
        }
    }
}
