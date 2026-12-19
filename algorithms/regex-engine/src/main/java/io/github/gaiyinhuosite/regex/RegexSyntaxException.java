package io.github.gaiyinhuosite.regex;

/**
 * Pattern syntax error. {@link #position()} is a 0-based index into the pattern.
 */
public final class RegexSyntaxException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final int position;
    private final String pattern;

    public RegexSyntaxException(String pattern, int position, String message) {
        super(format(pattern, position, message));
        this.pattern = pattern;
        this.position = position;
    }

    public int position() {
        return position;
    }

    public String pattern() {
        return pattern;
    }

    private static String format(String pattern, int position, String message) {
        StringBuilder out = new StringBuilder();
        out.append("position ").append(position).append(": ").append(message);
        if (pattern != null) {
            out.append('\n').append(pattern).append('\n');
            int caret = Math.max(0, Math.min(position, pattern.length()));
            out.append(" ".repeat(caret)).append('^');
        }
        return out.toString();
    }
}
