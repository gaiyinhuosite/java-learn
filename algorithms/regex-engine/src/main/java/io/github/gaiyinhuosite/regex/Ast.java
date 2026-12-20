package io.github.gaiyinhuosite.regex;

import java.util.List;

/** Regular-expression abstract syntax tree. */
sealed interface Ast {

    record Empty() implements Ast {}

    record Literal(char ch) implements Ast {}

    record Dot() implements Ast {}

    record Klass(CharClass chars) implements Ast {}

    record Concat(List<Ast> parts) implements Ast {}

    record Alt(Ast left, Ast right) implements Ast {}

    record Star(Ast body) implements Ast {}

    record Plus(Ast body) implements Ast {}

    record Optional(Ast body) implements Ast {}

    record Group(int index, Ast body) implements Ast {}

    record Begin() implements Ast {}

    record End() implements Ast {}
}
