package io.github.gaiyinhuosite.csv;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * Filter language: {@code column op value}, combined with {@code AND} / {@code OR} and parentheses.
 * Numbers compare as decimals when both sides parse; otherwise the comparison is textual.
 */
public final class WhereFilter {

    private final Expr expr;

    private WhereFilter(Expr expr) {
        this.expr = expr;
    }

    public static WhereFilter parse(String source) {
        return new WhereFilter(new Parser(source).parse());
    }

    public boolean test(Table table, List<String> row) {
        return expr.test(table, row);
    }

    private interface Expr {
        boolean test(Table table, List<String> row);
    }

    private record Or(Expr left, Expr right) implements Expr {
        @Override
        public boolean test(Table table, List<String> row) {
            return left.test(table, row) || right.test(table, row);
        }
    }

    private record And(Expr left, Expr right) implements Expr {
        @Override
        public boolean test(Table table, List<String> row) {
            return left.test(table, row) && right.test(table, row);
        }
    }

    private record Cmp(String column, String op, String value) implements Expr {
        @Override
        public boolean test(Table table, List<String> row) {
            String cell = table.cell(row, column);
            int cmp = compare(cell, value);
            return switch (op) {
                case "=", "==" -> cmp == 0;
                case "!=", "<>" -> cmp != 0;
                case "<" -> cmp < 0;
                case "<=" -> cmp <= 0;
                case ">" -> cmp > 0;
                case ">=" -> cmp >= 0;
                default -> throw new CsvException("unknown operator: " + op);
            };
        }
    }

    static int compare(String left, String right) {
        BigDecimal a = number(left);
        BigDecimal b = number(right);
        if (a != null && b != null) {
            return a.compareTo(b);
        }
        return left.compareTo(right);
    }

    static BigDecimal number(String text) {
        if (text == null) {
            return null;
        }
        String trimmed = text.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        try {
            return new BigDecimal(trimmed);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static final class Parser {
        private final String source;
        private final List<Token> tokens;
        private int index;

        Parser(String source) {
            this.source = source == null ? "" : source;
            this.tokens = tokenize(this.source);
        }

        Expr parse() {
            if (peek().type == Type.EOF) {
                throw new CsvException("empty where expression");
            }
            Expr expr = parseOr();
            if (peek().type != Type.EOF) {
                throw new CsvException("unexpected token in where: " + peek().text);
            }
            return expr;
        }

        private Expr parseOr() {
            Expr left = parseAnd();
            while (matchKeyword("OR")) {
                left = new Or(left, parseAnd());
            }
            return left;
        }

        private Expr parseAnd() {
            Expr left = parseCmp();
            while (matchKeyword("AND")) {
                left = new And(left, parseCmp());
            }
            return left;
        }

        private Expr parseCmp() {
            if (match(Type.LPAREN)) {
                Expr inner = parseOr();
                consume(Type.RPAREN, "expected ')' in where");
                return inner;
            }
            Token column = consume(Type.IDENT, "expected column name");
            Token op = peek();
            if (op.type != Type.OP) {
                throw new CsvException("expected comparison operator after " + column.text);
            }
            index++;
            Token value = peek();
            if (value.type != Type.IDENT && value.type != Type.STRING && value.type != Type.NUMBER) {
                throw new CsvException("expected value after " + op.text);
            }
            index++;
            return new Cmp(column.text, op.text, value.text);
        }

        private boolean matchKeyword(String keyword) {
            Token token = peek();
            if (token.type == Type.IDENT && token.text.equalsIgnoreCase(keyword)) {
                index++;
                return true;
            }
            return false;
        }

        private boolean match(Type type) {
            if (peek().type == type) {
                index++;
                return true;
            }
            return false;
        }

        private Token consume(Type type, String message) {
            if (peek().type == type) {
                return tokens.get(index++);
            }
            throw new CsvException(message);
        }

        private Token peek() {
            return tokens.get(index);
        }

        private static List<Token> tokenize(String source) {
            List<Token> tokens = new ArrayList<>();
            int i = 0;
            while (i < source.length()) {
                char c = source.charAt(i);
                if (Character.isWhitespace(c)) {
                    i++;
                    continue;
                }
                if (c == '(') {
                    tokens.add(new Token(Type.LPAREN, "("));
                    i++;
                    continue;
                }
                if (c == ')') {
                    tokens.add(new Token(Type.RPAREN, ")"));
                    i++;
                    continue;
                }
                if (c == '"' || c == '\'') {
                    char quote = c;
                    i++;
                    StringBuilder text = new StringBuilder();
                    while (i < source.length() && source.charAt(i) != quote) {
                        text.append(source.charAt(i));
                        i++;
                    }
                    if (i >= source.length()) {
                        throw new CsvException("unclosed string in where");
                    }
                    i++;
                    tokens.add(new Token(Type.STRING, text.toString()));
                    continue;
                }
                if ("=<>!".indexOf(c) >= 0) {
                    if (i + 1 < source.length()) {
                        String two = source.substring(i, i + 2);
                        if (two.equals("==") || two.equals("!=") || two.equals("<>") || two.equals("<=") || two.equals(">=")) {
                            tokens.add(new Token(Type.OP, two));
                            i += 2;
                            continue;
                        }
                    }
                    if (c == '=' || c == '<' || c == '>') {
                        tokens.add(new Token(Type.OP, String.valueOf(c)));
                        i++;
                        continue;
                    }
                    throw new CsvException("bad operator in where: " + c);
                }
                int start = i;
                if (c == '-' || c == '+' || Character.isDigit(c)) {
                    i++;
                    while (i < source.length() && (Character.isDigit(source.charAt(i)) || source.charAt(i) == '.')) {
                        i++;
                    }
                    String raw = source.substring(start, i);
                    if (number(raw) != null) {
                        tokens.add(new Token(Type.NUMBER, raw));
                        continue;
                    }
                    i = start;
                }
                if (isIdentStart(c)) {
                    i++;
                    while (i < source.length() && isIdentPart(source.charAt(i))) {
                        i++;
                    }
                    tokens.add(new Token(Type.IDENT, source.substring(start, i)));
                    continue;
                }
                throw new CsvException("unexpected character in where: " + c);
            }
            tokens.add(new Token(Type.EOF, ""));
            return tokens;
        }

        private static boolean isIdentStart(char c) {
            return Character.isLetter(c) || c == '_';
        }

        private static boolean isIdentPart(char c) {
            return isIdentStart(c) || Character.isDigit(c);
        }
    }

    private enum Type {
        IDENT, STRING, NUMBER, OP, LPAREN, RPAREN, EOF
    }

    private record Token(Type type, String text) {}
}
