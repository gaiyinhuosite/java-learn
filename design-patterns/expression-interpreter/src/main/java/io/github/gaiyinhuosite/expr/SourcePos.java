package io.github.gaiyinhuosite.expr;

/** 1-based line and column in the original source. */
public record SourcePos(int line, int column) {

    public SourcePos {
        if (line < 1 || column < 1) {
            throw new IllegalArgumentException("line and column are 1-based");
        }
    }
}
