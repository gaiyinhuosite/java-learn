package io.github.gaiyinhuosite.jsonq;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * A JSONPath subset. Selectors are {@code $}, {@code .name}, {@code .*}, {@code ['name']},
 * {@code [n]} (negative counts from the end), {@code [*]}, {@code [start:end:step]}, {@code ..},
 * and {@code [?(expr)]}. Filters use {@code == != < <= > >=} and {@code &&} / {@code ||}
 * ({@code &&} binds tighter). Comparisons are numeric for numbers ({@link java.math.BigDecimal})
 * and code-unit order for strings. A path that selects nothing is absent: {@code ==} is false and
 * {@code !=} is true. In a filter, only {@code false}, {@code null}, and an absent path are
 * false; {@code 0} and {@code ""} are true.
 */
public final class JsonPath {

    private JsonPath() {}

    public static List<JsonValue> query(JsonValue root, String expression) {
        Objects.requireNonNull(root, "root");
        if (expression == null) {
            throw new IllegalArgumentException("expression");
        }
        List<Segment> segments = new PathParser(expression).parse();
        List<JsonValue> current = new ArrayList<>();
        current.add(root);
        for (Segment segment : segments) {
            List<JsonValue> next = new ArrayList<>();
            for (JsonValue node : current) {
                next.addAll(segment.select(node, root));
            }
            current = next;
        }
        return List.copyOf(current);
    }

    private enum Op {
        EQ, NE, LT, LE, GT, GE
    }

    private enum Rank {
        LT, EQ, GT, UNORDERED
    }

    private interface Segment {
        List<JsonValue> select(JsonValue node, JsonValue root);
    }

    private interface Selector {
        List<JsonValue> apply(JsonValue node, JsonValue root);

        /**
         * Whether {@code child} is one of the values {@link #apply} would return for {@code parent}.
         * Descendant search uses this so a match is emitted in document order, before the walk
         * continues into that child.
         */
        boolean picks(JsonValue parent, int childIndex, String key, JsonValue child, JsonValue root);
    }

    private interface Expr {
        boolean test(JsonValue current, JsonValue root);
    }

    private interface ValueExpr {
        List<JsonValue> eval(JsonValue current, JsonValue root);
    }

    private record ChildSegment(Selector selector) implements Segment {
        @Override
        public List<JsonValue> select(JsonValue node, JsonValue root) {
            return selector.apply(node, root);
        }
    }

    private record DescendSegment(Selector selector) implements Segment {
        @Override
        public List<JsonValue> select(JsonValue node, JsonValue root) {
            List<JsonValue> out = new ArrayList<>();
            walk(node, root, out);
            return out;
        }

        private void walk(JsonValue node, JsonValue root, List<JsonValue> out) {
            if (node instanceof JsonObject object) {
                int childIndex = 0;
                for (Map.Entry<String, JsonValue> entry : object.members().entrySet()) {
                    JsonValue child = entry.getValue();
                    if (selector.picks(node, childIndex, entry.getKey(), child, root)) {
                        out.add(child);
                    }
                    walk(child, root, out);
                    childIndex++;
                }
            } else if (node instanceof JsonArray array) {
                List<JsonValue> elements = array.elements();
                for (int childIndex = 0; childIndex < elements.size(); childIndex++) {
                    JsonValue child = elements.get(childIndex);
                    if (selector.picks(node, childIndex, null, child, root)) {
                        out.add(child);
                    }
                    walk(child, root, out);
                }
            }
        }
    }

    private record NameSelector(String name) implements Selector {
        @Override
        public List<JsonValue> apply(JsonValue node, JsonValue root) {
            if (node instanceof JsonObject object && object.contains(name)) {
                return List.of(object.get(name));
            }
            return List.of();
        }

        @Override
        public boolean picks(JsonValue parent, int childIndex, String key, JsonValue child, JsonValue root) {
            return name.equals(key);
        }
    }

    private record WildcardSelector() implements Selector {
        @Override
        public List<JsonValue> apply(JsonValue node, JsonValue root) {
            if (node instanceof JsonObject object) {
                return object.values();
            }
            if (node instanceof JsonArray array) {
                return array.elements();
            }
            return List.of();
        }

        @Override
        public boolean picks(JsonValue parent, int childIndex, String key, JsonValue child, JsonValue root) {
            return parent instanceof JsonObject || parent instanceof JsonArray;
        }
    }

    private record IndexSelector(long index) implements Selector {
        @Override
        public List<JsonValue> apply(JsonValue node, JsonValue root) {
            if (!(node instanceof JsonArray array)) {
                return List.of();
            }
            long resolved = index < 0 ? index + array.size() : index;
            if (resolved < 0 || resolved >= array.size()) {
                return List.of();
            }
            return List.of(array.get((int) resolved));
        }

        @Override
        public boolean picks(JsonValue parent, int childIndex, String key, JsonValue child, JsonValue root) {
            if (!(parent instanceof JsonArray array)) {
                return false;
            }
            long resolved = index < 0 ? index + array.size() : index;
            return resolved == childIndex;
        }
    }

    /** {@code start} and {@code end} are null when the slice omits them. End is exclusive. */
    private record SliceSelector(Long start, Long end, Long step) implements Selector {
        @Override
        public List<JsonValue> apply(JsonValue node, JsonValue root) {
            if (!(node instanceof JsonArray array)) {
                return List.of();
            }
            int length = array.size();
            long stride = step == null ? 1L : step;
            long from = bound(start, stride, length, true);
            long to = bound(end, stride, length, false);
            List<JsonValue> out = new ArrayList<>();
            if (stride > 0) {
                for (long i = from; i < to; i = add(i, stride)) {
                    out.add(array.get((int) i));
                }
            } else {
                for (long i = from; i > to; i = add(i, stride)) {
                    out.add(array.get((int) i));
                }
            }
            return out;
        }

        @Override
        public boolean picks(JsonValue parent, int childIndex, String key, JsonValue child, JsonValue root) {
            if (!(parent instanceof JsonArray array)) {
                return false;
            }
            int length = array.size();
            long stride = step == null ? 1L : step;
            long from = bound(start, stride, length, true);
            long to = bound(end, stride, length, false);
            long i = childIndex;
            if (stride == Long.MIN_VALUE) {
                return i == from;
            }
            if (stride > 0) {
                if (i < from || i >= to) {
                    return false;
                }
                return (i - from) % stride == 0;
            }
            if (i > from || i <= to) {
                return false;
            }
            return (from - i) % (-stride) == 0;
        }

        /** Same clamps as Python {@code slice.indices}. */
        private static long bound(Long spec, long stride, int length, boolean start) {
            if (spec == null) {
                if (start) {
                    return stride < 0 ? length - 1L : 0L;
                }
                return stride < 0 ? -1L : length;
            }
            long value = spec;
            if (value < 0) {
                value += length;
            }
            if (value < 0) {
                return stride < 0 ? -1L : 0L;
            }
            if (value >= length) {
                return stride < 0 ? length - 1L : length;
            }
            return value;
        }

        private static long add(long index, long stride) {
            long sum = index + stride;
            if (stride > 0 && sum < index) {
                return Long.MAX_VALUE;
            }
            if (stride < 0 && sum > index) {
                return Long.MIN_VALUE;
            }
            return sum;
        }
    }

    private record FilterSelector(Expr expr) implements Selector {
        @Override
        public List<JsonValue> apply(JsonValue node, JsonValue root) {
            List<JsonValue> children = children(node);
            if (children.isEmpty()) {
                return List.of();
            }
            List<JsonValue> out = new ArrayList<>();
            for (JsonValue child : children) {
                if (expr.test(child, root)) {
                    out.add(child);
                }
            }
            return out;
        }

        @Override
        public boolean picks(JsonValue parent, int childIndex, String key, JsonValue child, JsonValue root) {
            return (parent instanceof JsonArray || parent instanceof JsonObject) && expr.test(child, root);
        }

        private static List<JsonValue> children(JsonValue node) {
            if (node instanceof JsonArray array) {
                return array.elements();
            }
            if (node instanceof JsonObject object) {
                return object.values();
            }
            return List.of();
        }
    }

    private record OrExpr(Expr left, Expr right) implements Expr {
        @Override
        public boolean test(JsonValue current, JsonValue root) {
            return left.test(current, root) || right.test(current, root);
        }
    }

    private record AndExpr(Expr left, Expr right) implements Expr {
        @Override
        public boolean test(JsonValue current, JsonValue root) {
            return left.test(current, root) && right.test(current, root);
        }
    }

    private record TruthyExpr(ValueExpr expr) implements Expr {
        @Override
        public boolean test(JsonValue current, JsonValue root) {
            for (JsonValue value : expr.eval(current, root)) {
                if (truthy(value)) {
                    return true;
                }
            }
            return false;
        }
    }

    private record CompareExpr(ValueExpr left, Op op, ValueExpr right) implements Expr {
        @Override
        public boolean test(JsonValue current, JsonValue root) {
            return compare(left.eval(current, root), op, right.eval(current, root));
        }
    }

    private record LiteralExpr(JsonValue value) implements ValueExpr {
        @Override
        public List<JsonValue> eval(JsonValue current, JsonValue root) {
            return List.of(value);
        }
    }

    private record GroupedExpr(Expr expr) implements ValueExpr {
        @Override
        public List<JsonValue> eval(JsonValue current, JsonValue root) {
            return List.of(expr.test(current, root) ? JsonBoolean.TRUE : JsonBoolean.FALSE);
        }
    }

    private record PathExpr(boolean absolute, List<Segment> segments) implements ValueExpr {
        @Override
        public List<JsonValue> eval(JsonValue current, JsonValue root) {
            List<JsonValue> matched = new ArrayList<>();
            matched.add(absolute ? root : current);
            for (Segment segment : segments) {
                List<JsonValue> next = new ArrayList<>();
                for (JsonValue node : matched) {
                    next.addAll(segment.select(node, root));
                }
                matched = next;
                if (matched.isEmpty()) {
                    break;
                }
            }
            return matched;
        }
    }

    private static boolean compare(List<JsonValue> left, Op op, List<JsonValue> right) {
        return switch (op) {
            case EQ -> anyEqual(left, right);
            case NE -> !anyEqual(left, right);
            case LT, LE, GT, GE -> anyOrdered(left, right, op);
        };
    }

    private static boolean anyEqual(List<JsonValue> left, List<JsonValue> right) {
        for (JsonValue l : left) {
            for (JsonValue r : right) {
                if (l.equals(r)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean anyOrdered(List<JsonValue> left, List<JsonValue> right, Op op) {
        for (JsonValue l : left) {
            for (JsonValue r : right) {
                Rank rank = rank(l, r);
                boolean matched = switch (op) {
                    case LT -> rank == Rank.LT;
                    case LE -> rank == Rank.LT || rank == Rank.EQ;
                    case GT -> rank == Rank.GT;
                    case GE -> rank == Rank.GT || rank == Rank.EQ;
                    case EQ, NE -> throw new IllegalStateException(op.name());
                };
                if (matched) {
                    return true;
                }
            }
        }
        return false;
    }

    private static Rank rank(JsonValue left, JsonValue right) {
        if (left instanceof JsonNumber ln && right instanceof JsonNumber rn) {
            return fromCompare(ln.decimal().compareTo(rn.decimal()));
        }
        if (left instanceof JsonString ls && right instanceof JsonString rs) {
            return fromCompare(ls.value().compareTo(rs.value()));
        }
        return Rank.UNORDERED;
    }

    private static Rank fromCompare(int cmp) {
        if (cmp < 0) {
            return Rank.LT;
        }
        if (cmp > 0) {
            return Rank.GT;
        }
        return Rank.EQ;
    }

    private static boolean truthy(JsonValue value) {
        if (value instanceof JsonNull) {
            return false;
        }
        if (value instanceof JsonBoolean bool) {
            return bool.value();
        }
        return true;
    }

    private static final class PathParser {
        private final Cursor cursor;

        private PathParser(String expression) {
            this.cursor = new Cursor(expression);
        }

        private List<Segment> parse() {
            cursor.skipWs();
            expect('$');
            List<Segment> segments = parseSegments();
            cursor.skipWs();
            if (!cursor.done()) {
                throw cursor.fail("unexpected trailing content");
            }
            return segments;
        }

        private List<Segment> parseSegments() {
            List<Segment> segments = new ArrayList<>();
            while (!cursor.done()) {
                cursor.skipWs();
                if (cursor.done()) {
                    break;
                }
                char c = cursor.peek();
                if (c == '.') {
                    segments.add(parseDot());
                } else if (c == '[') {
                    segments.add(new ChildSegment(parseBracket()));
                } else {
                    break;
                }
            }
            return segments;
        }

        private Segment parseDot() {
            cursor.bump();
            if (!cursor.done() && cursor.peek() == '.') {
                cursor.bump();
                cursor.skipWs();
                return new DescendSegment(parseDescendantSelector());
            }
            cursor.skipWs();
            if (cursor.done()) {
                throw cursor.fail("expected name or '*'");
            }
            if (cursor.peek() == '*') {
                cursor.bump();
                return new ChildSegment(new WildcardSelector());
            }
            if (isIdentStart(cursor.peek())) {
                return new ChildSegment(new NameSelector(parseIdent()));
            }
            throw cursor.fail("expected name or '*'");
        }

        private Selector parseDescendantSelector() {
            if (cursor.done()) {
                throw cursor.fail("expected name, '*', or '['");
            }
            if (cursor.peek() == '*') {
                cursor.bump();
                return new WildcardSelector();
            }
            if (cursor.peek() == '[') {
                return parseBracket();
            }
            if (isIdentStart(cursor.peek())) {
                return new NameSelector(parseIdent());
            }
            throw cursor.fail("expected name, '*', or '['");
        }

        private Selector parseBracket() {
            expect('[');
            cursor.skipWs();
            if (cursor.done()) {
                throw cursor.fail("unterminated bracket");
            }
            Selector selector;
            char c = cursor.peek();
            if (c == '?') {
                selector = parseFilter();
            } else if (c == '*') {
                cursor.bump();
                selector = new WildcardSelector();
            } else if (c == '\'' || c == '"') {
                selector = new NameSelector(JsonText.readString(cursor, c));
            } else if (c == ':' || c == '-' || isDigit(c)) {
                selector = parseIndexOrSlice();
            } else {
                throw cursor.fail("expected index, slice, name, '*', or filter");
            }
            cursor.skipWs();
            expect(']');
            return selector;
        }

        private Selector parseIndexOrSlice() {
            if (cursor.peek() == ':') {
                return parseSliceTail(null);
            }
            long startOrIndex = parseLong();
            cursor.skipWs();
            if (cursor.done() || cursor.peek() != ':') {
                return new IndexSelector(startOrIndex);
            }
            return parseSliceTail(startOrIndex);
        }

        private Selector parseSliceTail(Long start) {
            expect(':');
            cursor.skipWs();
            Long end = null;
            if (!cursor.done() && (cursor.peek() == '-' || isDigit(cursor.peek()))) {
                end = parseLong();
                cursor.skipWs();
            }
            Long step = null;
            if (!cursor.done() && cursor.peek() == ':') {
                cursor.bump();
                cursor.skipWs();
                if (!cursor.done() && (cursor.peek() == '-' || isDigit(cursor.peek()))) {
                    int stepLine = cursor.line();
                    int stepColumn = cursor.column();
                    step = parseLong();
                    if (step == 0L) {
                        throw cursor.failAt(stepLine, stepColumn, "slice step must not be 0");
                    }
                }
            }
            return new SliceSelector(start, end, step);
        }

        private long parseLong() {
            int startLine = cursor.line();
            int startColumn = cursor.column();
            boolean negative = false;
            if (cursor.peek() == '-') {
                negative = true;
                cursor.bump();
                if (cursor.done() || !isDigit(cursor.peek())) {
                    throw cursor.failAt(startLine, startColumn, "invalid index");
                }
            }
            if (!isDigit(cursor.peek())) {
                throw cursor.failAt(startLine, startColumn, "invalid index");
            }
            if (cursor.peek() == '0') {
                cursor.bump();
                if (!cursor.done() && isDigit(cursor.peek())) {
                    throw cursor.failAt(startLine, startColumn, "leading zero");
                }
                return 0L;
            }
            long value = 0;
            while (!cursor.done() && isDigit(cursor.peek())) {
                int digit = cursor.peek() - '0';
                if (value > (Long.MAX_VALUE - digit) / 10) {
                    throw cursor.failAt(startLine, startColumn, "number out of range");
                }
                value = value * 10L + digit;
                cursor.bump();
            }
            return negative ? -value : value;
        }

        private Selector parseFilter() {
            expect('?');
            cursor.skipWs();
            expect('(');
            Expr expr = parseOr();
            cursor.skipWs();
            expect(')');
            return new FilterSelector(expr);
        }

        private Expr parseOr() {
            Expr left = parseAnd();
            while (true) {
                cursor.skipWs();
                if (cursor.done() || cursor.peek() != '|') {
                    return left;
                }
                if (!cursor.startsWith("||")) {
                    throw cursor.fail("invalid operator");
                }
                cursor.bump();
                cursor.bump();
                left = new OrExpr(left, parseAnd());
            }
        }

        private Expr parseAnd() {
            Expr left = parseComparison();
            while (true) {
                cursor.skipWs();
                if (cursor.done() || cursor.peek() != '&') {
                    return left;
                }
                if (!cursor.startsWith("&&")) {
                    throw cursor.fail("invalid operator");
                }
                cursor.bump();
                cursor.bump();
                left = new AndExpr(left, parseComparison());
            }
        }

        private Expr parseComparison() {
            ValueExpr left = parseOperand();
            cursor.skipWs();
            Op op = tryComparison();
            if (op == null) {
                return new TruthyExpr(left);
            }
            ValueExpr right = parseOperand();
            return new CompareExpr(left, op, right);
        }

        private Op tryComparison() {
            if (cursor.done()) {
                return null;
            }
            char c = cursor.peek();
            if (c == '=' || c == '!') {
                String pair = c == '=' ? "==" : "!=";
                if (!cursor.startsWith(pair)) {
                    throw cursor.fail("invalid operator");
                }
                cursor.bump();
                cursor.bump();
                return c == '=' ? Op.EQ : Op.NE;
            }
            if (c == '<') {
                cursor.bump();
                if (!cursor.done() && cursor.peek() == '=') {
                    cursor.bump();
                    return Op.LE;
                }
                return Op.LT;
            }
            if (c == '>') {
                cursor.bump();
                if (!cursor.done() && cursor.peek() == '=') {
                    cursor.bump();
                    return Op.GE;
                }
                return Op.GT;
            }
            return null;
        }

        private ValueExpr parseOperand() {
            cursor.skipWs();
            if (cursor.done()) {
                throw cursor.fail("expected value");
            }
            char c = cursor.peek();
            if (c == '(') {
                cursor.bump();
                Expr inner = parseOr();
                cursor.skipWs();
                expect(')');
                return new GroupedExpr(inner);
            }
            if (c == '$' || c == '@') {
                return parsePathValue();
            }
            if (c == '\'' || c == '"') {
                return new LiteralExpr(new JsonString(JsonText.readString(cursor, c)));
            }
            if (c == '-' || isDigit(c)) {
                return new LiteralExpr(JsonNumber.of(JsonNumbers.scan(cursor)));
            }
            if (consumeWord("true")) {
                return new LiteralExpr(JsonBoolean.TRUE);
            }
            if (consumeWord("false")) {
                return new LiteralExpr(JsonBoolean.FALSE);
            }
            if (consumeWord("null")) {
                return new LiteralExpr(JsonNull.INSTANCE);
            }
            throw cursor.fail("expected value");
        }

        private ValueExpr parsePathValue() {
            boolean absolute = cursor.peek() == '$';
            cursor.bump();
            return new PathExpr(absolute, parseSegments());
        }

        private String parseIdent() {
            if (cursor.done() || !isIdentStart(cursor.peek())) {
                throw cursor.fail("expected name");
            }
            StringBuilder name = new StringBuilder();
            name.append(cursor.bump());
            while (!cursor.done() && isIdentPart(cursor.peek())) {
                name.append(cursor.bump());
            }
            return name.toString();
        }

        private boolean consumeWord(String word) {
            if (!cursor.startsWith(word)) {
                return false;
            }
            int after = cursor.index() + word.length();
            if (after < cursor.text().length() && isIdentPart(cursor.text().charAt(after))) {
                return false;
            }
            for (int i = 0; i < word.length(); i++) {
                cursor.bump();
            }
            return true;
        }

        private void expect(char c) {
            if (cursor.done() || cursor.peek() != c) {
                throw cursor.fail("expected '" + c + "'");
            }
            cursor.bump();
        }

        private static boolean isIdentStart(char c) {
            return c == '_' || Character.isLetter(c);
        }

        private static boolean isIdentPart(char c) {
            return c == '_' || Character.isLetterOrDigit(c);
        }

        private static boolean isDigit(char c) {
            return c >= '0' && c <= '9';
        }
    }
}
