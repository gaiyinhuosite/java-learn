package io.github.gaiyinhuosite.regex;

import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;

/**
 * A successful match. Group 0 is the whole match. Unmatched optional groups have
 * start and end of {@code -1}.
 */
public final class MatchResult {

    private final String input;
    private final int[] starts;
    private final int[] ends;

    MatchResult(String input, int[] starts, int[] ends) {
        this.input = Objects.requireNonNull(input, "input");
        this.starts = starts.clone();
        this.ends = ends.clone();
    }

    public boolean matched() {
        return starts[0] >= 0;
    }

    public int groupCount() {
        return starts.length - 1;
    }

    public int start() {
        return start(0);
    }

    public int end() {
        return end(0);
    }

    public int start(int group) {
        checkGroup(group);
        return starts[group];
    }

    public int end(int group) {
        checkGroup(group);
        return ends[group];
    }

    public String group() {
        return group(0);
    }

    public String group(int group) {
        int from = start(group);
        int to = end(group);
        if (from < 0 || to < 0) {
            return null;
        }
        return input.substring(from, to);
    }

    public Optional<String> optionalGroup(int group) {
        return Optional.ofNullable(group(group));
    }

    private void checkGroup(int group) {
        if (group < 0 || group >= starts.length) {
            throw new IndexOutOfBoundsException("group " + group);
        }
    }

    @Override
    public String toString() {
        return "MatchResult{span=" + Arrays.toString(new int[] {starts[0], ends[0]})
                + ", text=" + group() + "}";
    }
}
