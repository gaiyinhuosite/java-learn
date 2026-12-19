package io.github.gaiyinhuosite.regex;

import java.util.Objects;
import java.util.Optional;

/**
 * Compiled pattern. {@link #matches(String)} requires the whole input.
 * {@link #find(String)} returns the leftmost match.
 */
public final class Regex {

    private final String pattern;
    private final Inst[] program;
    private final int groupCount;

    private Regex(String pattern, Inst[] program, int groupCount) {
        this.pattern = pattern;
        this.program = program;
        this.groupCount = groupCount;
    }

    public static Regex compile(String pattern) {
        Objects.requireNonNull(pattern, "pattern");
        Parser.ParseResult parsed = new Parser(pattern).parse();
        Inst[] program = new Compiler().compile(parsed.ast());
        return new Regex(pattern, program, parsed.groupCount());
    }

    public String pattern() {
        return pattern;
    }

    public int groupCount() {
        return groupCount;
    }

    /** Full match: the pattern must consume {@code input} from start to end. */
    public Optional<MatchResult> matches(String input) {
        Objects.requireNonNull(input, "input");
        MatchResult result = new PikeVm(program, groupCount).match(input, true);
        return Optional.ofNullable(result);
    }

    /** Leftmost match, or empty if the pattern does not occur. */
    public Optional<MatchResult> find(String input) {
        Objects.requireNonNull(input, "input");
        MatchResult result = new PikeVm(program, groupCount).match(input, false);
        return Optional.ofNullable(result);
    }

    public boolean matchesFully(String input) {
        return matches(input).isPresent();
    }

    public boolean found(String input) {
        return find(input).isPresent();
    }
}
