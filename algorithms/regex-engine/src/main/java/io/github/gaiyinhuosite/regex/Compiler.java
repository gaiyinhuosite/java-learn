package io.github.gaiyinhuosite.regex;

import java.util.ArrayList;
import java.util.List;

/**
 * Thompson construction: each AST node becomes a fragment with one entry and
 * dangling exits patched later. Quantifiers emit {@code SPLIT} so the Pike VM
 * can prefer the greedy branch without backtracking.
 */
final class Compiler {

    private final List<Inst> prog = new ArrayList<>();

    Inst[] compile(Ast ast) {
        emit(Inst.save(0));
        compileNode(ast);
        emit(Inst.save(1));
        emit(Inst.match());
        return prog.toArray(Inst[]::new);
    }

    private void compileNode(Ast ast) {
        if (ast instanceof Ast.Empty) {
            return;
        }
        if (ast instanceof Ast.Literal lit) {
            emit(Inst.ch(lit.ch()));
            return;
        }
        if (ast instanceof Ast.Dot) {
            emit(Inst.any());
            return;
        }
        if (ast instanceof Ast.Klass klass) {
            emit(Inst.klass(klass.chars()));
            return;
        }
        if (ast instanceof Ast.Begin) {
            emit(Inst.bol());
            return;
        }
        if (ast instanceof Ast.End) {
            emit(Inst.eol());
            return;
        }
        if (ast instanceof Ast.Concat concat) {
            for (Ast part : concat.parts()) {
                compileNode(part);
            }
            return;
        }
        if (ast instanceof Ast.Alt alt) {
            compileAlt(alt);
            return;
        }
        if (ast instanceof Ast.Star star) {
            compileStar(star.body());
            return;
        }
        if (ast instanceof Ast.Plus plus) {
            compilePlus(plus.body());
            return;
        }
        if (ast instanceof Ast.Optional opt) {
            compileOptional(opt.body());
            return;
        }
        if (ast instanceof Ast.Group group) {
            emit(Inst.save(group.index() * 2));
            compileNode(group.body());
            emit(Inst.save(group.index() * 2 + 1));
            return;
        }
        throw new IllegalStateException("unknown ast " + ast.getClass().getName());
    }

    private void compileAlt(Ast.Alt alt) {
        int split = emit(Inst.split(0, 0));
        int left = prog.size();
        compileNode(alt.left());
        int jmp = emit(Inst.jmp(0));
        int right = prog.size();
        compileNode(alt.right());
        int after = prog.size();
        prog.get(split).x = left;
        prog.get(split).y = right;
        prog.get(jmp).x = after;
    }

    private void compileStar(Ast body) {
        int split = emit(Inst.split(0, 0));
        int loop = prog.size();
        compileNode(body);
        emit(Inst.jmp(split));
        int after = prog.size();
        prog.get(split).x = loop;
        prog.get(split).y = after;
    }

    private void compilePlus(Ast body) {
        int loop = prog.size();
        compileNode(body);
        int split = emit(Inst.split(loop, 0));
        prog.get(split).y = prog.size();
    }

    private void compileOptional(Ast body) {
        int split = emit(Inst.split(0, 0));
        int bodyPc = prog.size();
        compileNode(body);
        int after = prog.size();
        prog.get(split).x = bodyPc;
        prog.get(split).y = after;
    }

    private int emit(Inst inst) {
        prog.add(inst);
        return prog.size() - 1;
    }
}
