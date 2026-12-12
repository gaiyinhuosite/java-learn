package io.github.gaiyinhuosite.rules.engine;

/**
 * A value or type error while executing an expression. Line and column are 0 when the failure
 * is not tied to a source position.
 */
public final class EvaluationException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final String detail;
    private final int line;
    private final int column;

    public EvaluationException(String detail) {
        this(detail, 0, 0);
    }

    public EvaluationException(String detail, int line, int column) {
        super(format(detail, line, column));
        if (detail == null || detail.isBlank()) {
            throw new IllegalArgumentException("detail");
        }
        this.detail = detail;
        this.line = line;
        this.column = column;
    }

    public String detail() {
        return detail;
    }

    public int line() {
        return line;
    }

    public int column() {
        return column;
    }

    private static String format(String detail, int line, int column) {
        if (line <= 0) {
            return detail;
        }
        return "line " + line + ", column " + column + ": " + detail;
    }
}
