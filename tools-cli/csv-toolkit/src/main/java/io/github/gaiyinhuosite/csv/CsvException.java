package io.github.gaiyinhuosite.csv;

public final class CsvException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final int line;
    private final int column;

    public CsvException(String message) {
        this(message, 0, 0);
    }

    public CsvException(String message, int line, int column) {
        super(format(message, line, column));
        this.line = line;
        this.column = column;
    }

    public int line() {
        return line;
    }

    public int column() {
        return column;
    }

    private static String format(String message, int line, int column) {
        if (line <= 0) {
            return message;
        }
        return "line " + line + ", column " + column + ": " + message;
    }
}
