package io.github.gaiyinhuosite.expr;

/**
 * Lexer, parser, or evaluation failure. {@link #getMessage()} includes the source
 * line and a caret when the source is known.
 */
public final class ExprException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final String detail;
    private final String source;
    private final int line;
    private final int column;

    public ExprException(String detail, String source, int line, int column) {
        super(diagnostic(detail, source, line, column));
        this.detail = detail;
        this.source = source;
        this.line = line;
        this.column = column;
    }

    public ExprException(String detail, String source, SourcePos pos) {
        this(detail, source, pos.line(), pos.column());
    }

    public String detail() {
        return detail;
    }

    public String source() {
        return source;
    }

    public int line() {
        return line;
    }

    public int column() {
        return column;
    }

    private static String diagnostic(String detail, String source, int line, int column) {
        StringBuilder out = new StringBuilder();
        out.append("line ").append(line).append(", column ").append(column).append(": ").append(detail);
        if (source == null || line < 1) {
            return out.toString();
        }
        String[] lines = source.split("\n", -1);
        if (line > lines.length) {
            return out.toString();
        }
        String text = lines[line - 1];
        if (text.endsWith("\r")) {
            text = text.substring(0, text.length() - 1);
        }
        out.append(System.lineSeparator()).append(text).append(System.lineSeparator());
        int caret = Math.max(1, column);
        if (caret > 1) {
            out.append(" ".repeat(caret - 1));
        }
        out.append('^');
        return out.toString();
    }
}
