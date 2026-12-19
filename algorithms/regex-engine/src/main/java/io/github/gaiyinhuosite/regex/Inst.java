package io.github.gaiyinhuosite.regex;

/** One bytecode instruction produced by Thompson construction. */
final class Inst {

    enum Op {
        CHAR,
        ANY,
        CLASS,
        MATCH,
        JMP,
        SPLIT,
        SAVE,
        BOL,
        EOL
    }

    final Op op;
    final char ch;
    final CharClass chars;
    int x;
    int y;
    final int slot;

    private Inst(Op op, char ch, CharClass chars, int x, int y, int slot) {
        this.op = op;
        this.ch = ch;
        this.chars = chars;
        this.x = x;
        this.y = y;
        this.slot = slot;
    }

    static Inst ch(char ch) {
        return new Inst(Op.CHAR, ch, null, 0, 0, 0);
    }

    static Inst any() {
        return new Inst(Op.ANY, '\0', null, 0, 0, 0);
    }

    static Inst klass(CharClass chars) {
        return new Inst(Op.CLASS, '\0', chars, 0, 0, 0);
    }

    static Inst match() {
        return new Inst(Op.MATCH, '\0', null, 0, 0, 0);
    }

    static Inst jmp(int x) {
        return new Inst(Op.JMP, '\0', null, x, 0, 0);
    }

    static Inst split(int x, int y) {
        return new Inst(Op.SPLIT, '\0', null, x, y, 0);
    }

    static Inst save(int slot) {
        return new Inst(Op.SAVE, '\0', null, 0, 0, slot);
    }

    static Inst bol() {
        return new Inst(Op.BOL, '\0', null, 0, 0, 0);
    }

    static Inst eol() {
        return new Inst(Op.EOL, '\0', null, 0, 0, 0);
    }
}
