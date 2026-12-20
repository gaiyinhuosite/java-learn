package io.github.gaiyinhuosite.regex;

import java.util.ArrayList;
import java.util.List;

/**
 * Recursive-descent parser. Precedence, low to high: {@code |}, concatenation,
 * postfix {@code * + ?}, atoms.
 */
final class Parser {

    private final String pattern;
    private int index;
    private int groups;

    Parser(String pattern) {
        this.pattern = pattern;
    }

    ParseResult parse() {
        Ast ast = parseAlt();
        if (index < pattern.length()) {
            throw error("unexpected '" + pattern.charAt(index) + "'");
        }
        return new ParseResult(ast, groups);
    }

    private Ast parseAlt() {
        Ast left = parseConcat();
        while (peek('|')) {
            index++;
            Ast right = parseConcat();
            left = new Ast.Alt(left, right);
        }
        return left;
    }

    private Ast parseConcat() {
        List<Ast> parts = new ArrayList<>();
        while (index < pattern.length()) {
            char c = pattern.charAt(index);
            if (c == '|' || c == ')') {
                break;
            }
            parts.add(parseQuant());
        }
        if (parts.isEmpty()) {
            return new Ast.Empty();
        }
        if (parts.size() == 1) {
            return parts.get(0);
        }
        return new Ast.Concat(List.copyOf(parts));
    }

    private Ast parseQuant() {
        Ast atom = parseAtom();
        while (index < pattern.length()) {
            char c = pattern.charAt(index);
            if (c == '*') {
                index++;
                atom = new Ast.Star(atom);
            } else if (c == '+') {
                index++;
                atom = new Ast.Plus(atom);
            } else if (c == '?') {
                index++;
                atom = new Ast.Optional(atom);
            } else {
                break;
            }
        }
        return atom;
    }

    private Ast parseAtom() {
        if (index >= pattern.length()) {
            throw error("expected an atom");
        }
        char c = pattern.charAt(index);
        return switch (c) {
            case '(' -> parseGroup();
            case '[' -> parseClass();
            case '.' -> {
                index++;
                yield new Ast.Dot();
            }
            case '^' -> {
                index++;
                yield new Ast.Begin();
            }
            case '$' -> {
                index++;
                yield new Ast.End();
            }
            case '\\' -> new Ast.Literal(parseEscape(false));
            case '*', '+', '?' -> throw error("nothing to repeat");
            case ')', '|' -> throw error("unexpected '" + c + "'");
            default -> {
                index++;
                yield new Ast.Literal(c);
            }
        };
    }

    private Ast parseGroup() {
        int open = index;
        index++;
        groups++;
        int group = groups;
        Ast body = parseAlt();
        if (!peek(')')) {
            throw errorAt(open, "unclosed group");
        }
        index++;
        return new Ast.Group(group, body);
    }

    private Ast parseClass() {
        int open = index;
        index++;
        boolean negated = false;
        if (peek('^')) {
            negated = true;
            index++;
        }
        boolean[] bits = new boolean[Character.MAX_VALUE + 1];
        boolean any = false;
        if (peek(']')) {
            bits[']'] = true;
            any = true;
            index++;
        }
        while (index < pattern.length() && pattern.charAt(index) != ']') {
            char start = classChar();
            if (peek('-') && index + 1 < pattern.length() && pattern.charAt(index + 1) != ']') {
                index++;
                char end = classChar();
                if (end < start) {
                    throw error("range " + start + "-" + end + " is inverted");
                }
                for (char ch = start; ch <= end; ch++) {
                    bits[ch] = true;
                }
            } else {
                bits[start] = true;
            }
            any = true;
        }
        if (!peek(']')) {
            throw errorAt(open, "unclosed character class");
        }
        if (!any) {
            throw errorAt(open, "empty character class");
        }
        index++;
        return new Ast.Klass(new CharClass(bits, negated));
    }

    private char classChar() {
        if (index >= pattern.length()) {
            throw error("unclosed character class");
        }
        if (pattern.charAt(index) == '\\') {
            return parseEscape(true);
        }
        char c = pattern.charAt(index);
        index++;
        return c;
    }

    private char parseEscape(boolean inClass) {
        int slash = index;
        index++;
        if (index >= pattern.length()) {
            throw errorAt(slash, "trailing backslash");
        }
        char c = pattern.charAt(index);
        index++;
        return switch (c) {
            case 'n' -> '\n';
            case 't' -> '\t';
            case 'r' -> '\r';
            case 'f' -> '\f';
            case '\\', '.', '*', '+', '?', '|', '(', ')', '[', ']', '{', '}', '^', '$', '-', '/' -> c;
            default -> {
                if (inClass) {
                    yield c;
                }
                throw errorAt(slash, "unknown escape \\" + c);
            }
        };
    }

    private boolean peek(char c) {
        return index < pattern.length() && pattern.charAt(index) == c;
    }

    private RegexSyntaxException error(String message) {
        return errorAt(index, message);
    }

    private RegexSyntaxException errorAt(int position, String message) {
        return new RegexSyntaxException(pattern, position, message);
    }

    record ParseResult(Ast ast, int groupCount) {}
}
