package io.github.gaiyinhuosite.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.gaiyinhuosite.rules.engine.EvaluationException;
import io.github.gaiyinhuosite.rules.engine.FactContext;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Public so the fixtures below stay visible to {@code FactContext} in the engine package.
 */
public class EvaluationTest {

    @Test
    void arithmeticFollowsPrecedenceAndCoercesNumbers() {
        assertDecimal("7", Expressions.eval("1 + 2 * 3", FactContext.empty()));
        assertDecimal("9", Expressions.eval("(1 + 2) * 3", FactContext.empty()));
        assertDecimal("5", Expressions.eval("10 - 3 - 2", FactContext.empty()));
        assertDecimal("1", Expressions.eval("8 / 4 / 2", FactContext.empty()));
        assertDecimal("4", Expressions.eval("2 + 3 * 4 % 5", FactContext.empty()));
        assertDecimal("1", Expressions.eval("10 % 3", FactContext.empty()));
        assertDecimal("-1", Expressions.eval("-10 % 3", FactContext.empty()));
        assertDecimal("0.25", Expressions.eval("1 / 4", FactContext.empty()));
        assertDecimal("-6", Expressions.eval("2 * -3", FactContext.empty()));
        assertDecimal("2", Expressions.eval("-3 + 5", FactContext.empty()));
        assertDecimal("101", Expressions.eval("1e2 + 1", FactContext.empty()));
        assertDecimal("2", Expressions.eval("1.50 + 0.50", FactContext.empty()));

        BigDecimal third = assertInstanceOf(BigDecimal.class, Expressions.eval("1 / 3", FactContext.empty()));
        assertTrue(third.compareTo(new BigDecimal("0.333")) > 0);
        assertTrue(third.compareTo(new BigDecimal("0.334")) < 0);

        FactContext mixed = FactContext.of(Map.of("n", Long.valueOf(5L), "d", Double.valueOf(0.5d)));
        assertEquals(Boolean.TRUE, Expressions.eval("n == 5", mixed));
        assertEquals(Boolean.TRUE, Expressions.eval("d == 0.5", mixed));
        assertEquals(Boolean.TRUE, Expressions.eval("n > 4.5 && d <= 0.5", mixed));
        assertEquals(Boolean.TRUE, Expressions.eval("1 == 1.0", FactContext.empty()));
        assertEquals(Boolean.FALSE, Expressions.eval("1 == \"1\"", FactContext.empty()));
        assertEquals(Boolean.TRUE, Expressions.eval("[1, [2]] == [1, [2]]", FactContext.empty()));
    }

    @Test
    void logicalOperatorsShortCircuit() {
        FactContext facts = FactContext.of(Map.of("danger", "x", "probe", new Probe(false)));
        assertEquals(Boolean.FALSE, Expressions.eval("false && danger", facts));
        assertEquals(List.of(), facts.reads());

        FactContext orTrue = FactContext.of(Map.of("danger", "x"));
        assertEquals(Boolean.TRUE, Expressions.eval("true || danger", orTrue));
        assertEquals(List.of(), orTrue.reads());

        FactContext andTrue = FactContext.of(Map.of("danger", "x"));
        assertEquals(Boolean.TRUE, Expressions.eval("true && danger == \"x\"", andTrue));
        assertEquals(List.of("danger"), andTrue.reads());

        FactContext orFalse = FactContext.of(Map.of("danger", "x"));
        assertEquals(Boolean.TRUE, Expressions.eval("false || danger == \"x\"", orFalse));
        assertEquals(List.of("danger"), orFalse.reads());

        FactContext missing = FactContext.of(Map.of("danger", "x"));
        assertEquals(Boolean.FALSE, Expressions.eval("flag && danger", missing));
        assertEquals(List.of("flag"), missing.reads());

        assertEquals(Boolean.FALSE, Expressions.eval("false && (1 / 0)", FactContext.empty()));
        assertEquals(Boolean.TRUE, Expressions.eval("true || (1 / 0)", FactContext.empty()));
        assertThrows(EvaluationException.class, () -> Expressions.eval("true && (1 / 0)", FactContext.empty()));
        assertThrows(EvaluationException.class, () -> Expressions.eval("false || (1 / 0)", FactContext.empty()));

        FactContext quiet = FactContext.of(Map.of("probe", new Probe(false)));
        assertEquals(Boolean.FALSE, Expressions.eval("probe.ok && probe.boom", quiet));
        assertEquals(List.of("probe.ok"), quiet.reads());

        FactContext skipBoom = FactContext.of(Map.of("probe", new Probe(true)));
        assertEquals(Boolean.TRUE, Expressions.eval("probe.ok || probe.boom", skipBoom));
        assertEquals(List.of("probe.ok"), skipBoom.reads());

        FactContext callsBoom = FactContext.of(Map.of("probe", new Probe(false)));
        EvaluationException boom = assertThrows(
                EvaluationException.class,
                () -> Expressions.eval("probe.ok || probe.boom", callsBoom));
        assertTrue(boom.detail().contains("boom"));
        assertEquals(Boolean.TRUE, Expressions.eval("false && false || true", FactContext.empty()));
        assertEquals(Boolean.TRUE, Expressions.eval("true || false && false", FactContext.empty()));
        assertEquals(Boolean.FALSE, Expressions.eval("!false && false", FactContext.empty()));
        assertEquals(Boolean.TRUE, Expressions.eval("!(false && false)", FactContext.empty()));
    }

    @Test
    void membershipContainsAndMatches() {
        Map<String, Object> order = new LinkedHashMap<>();
        order.put("note", "VIP-1001");
        order.put("tags", List.of("gift", "vip"));
        FactContext ctx = FactContext.of(Map.of(
                "user", Map.of("country", "CN"),
                "order", order,
                "qty", Integer.valueOf(2)));

        assertEquals(Boolean.TRUE, Expressions.eval("user.country in [\"CN\", \"US\"]", ctx));
        assertEquals(Boolean.FALSE, Expressions.eval("user.country in [\"US\", \"SG\"]", ctx));
        assertEquals(Boolean.TRUE, Expressions.eval("qty in [1, 2, 3]", ctx));
        assertEquals(Boolean.TRUE, Expressions.eval("1 in [1 + 0, 2]", ctx));
        assertEquals(Boolean.TRUE, Expressions.eval("null in [null, 1]", FactContext.empty()));
        assertEquals(Boolean.FALSE, Expressions.eval("order.missing in [\"CN\"]", ctx));
        assertEquals(Boolean.TRUE, Expressions.eval("order.tags contains \"vip\"", ctx));
        assertEquals(Boolean.FALSE, Expressions.eval("order.tags contains \"nope\"", ctx));
        assertEquals(Boolean.TRUE, Expressions.eval("[\"a\", \"b\"] contains \"a\"", ctx));
        assertEquals(Boolean.TRUE, Expressions.eval("\"hello\" contains \"ell\"", ctx));
        assertEquals(Boolean.FALSE, Expressions.eval("\"hello\" contains \"x\"", ctx));
        assertEquals(Boolean.FALSE, Expressions.eval("order.missing contains \"a\"", ctx));
        assertEquals(Boolean.TRUE, Expressions.eval("order.note matches \"VIP-\\\\d+\"", ctx));
        assertEquals(Boolean.FALSE, Expressions.eval("order.note matches \"\\\\d+\"", ctx));
        assertEquals(Boolean.TRUE, Expressions.eval("order.note matches \".*password.*\" || order.note matches \"VIP-.*\"", ctx));
        assertEquals(Boolean.FALSE, Expressions.eval("order.missing matches \".*\"", ctx));
        assertEquals(Boolean.TRUE, Expressions.eval("\"\\u0041\" == \"A\"", FactContext.empty()));
        assertEquals(Boolean.TRUE, Expressions.eval("\"a\\nb\" == \"a\\nb\"", FactContext.empty()));

        EvaluationException regex = assertThrows(
                EvaluationException.class,
                () -> Expressions.eval("\"a\" matches \"[\"", FactContext.empty()));
        assertTrue(regex.detail().contains("invalid regex"));
        assertTrue(regex.line() >= 1);
        assertThrows(EvaluationException.class, () -> Expressions.eval("1 in 2", FactContext.empty()));
        assertThrows(EvaluationException.class, () -> Expressions.eval("1 contains 2", FactContext.empty()));
    }

    @Test
    void missingFieldsAreNullAndDoNotThrow() {
        Map<String, Object> customer = new LinkedHashMap<>();
        customer.put("name", "ann");
        Map<String, Object> order = new LinkedHashMap<>();
        order.put("amount", new BigDecimal("10"));
        order.put("coupon", null);
        order.put("customer", customer);
        FactContext ctx = FactContext.of(Map.of(
                "order", order,
                "member", new Member("GOLD"),
                "box", new Box("A")));

        assertEquals(Boolean.TRUE, Expressions.eval("order.coupon == null", ctx));
        assertEquals(Boolean.TRUE, Expressions.eval("order.missing == null", ctx));
        assertEquals(Boolean.FALSE, Expressions.eval("order.missing != null", ctx));
        assertEquals(Boolean.FALSE, Expressions.eval("order.missing > 0", ctx));
        assertEquals(Boolean.FALSE, Expressions.eval("order.missing >= order.amount", ctx));
        assertEquals(Boolean.TRUE, Expressions.eval("order.customer.name == \"ann\"", ctx));
        assertEquals(Boolean.TRUE, Expressions.eval("order.customer.city == null", ctx));
        assertEquals(Boolean.TRUE, Expressions.eval("order.ship.city == null", ctx));
        assertEquals(Boolean.TRUE, Expressions.eval("order.amount + order.missing == null", ctx));
        assertEquals(Boolean.TRUE, Expressions.eval("!order.missing", ctx));
        assertEquals(Boolean.TRUE, Expressions.eval("member.vipLevel == \"GOLD\"", ctx));
        assertEquals(Boolean.TRUE, Expressions.eval("member.city == null", ctx));
        assertEquals(Boolean.TRUE, Expressions.eval("member.missing == null", ctx));
        assertEquals(Boolean.TRUE, Expressions.eval("member.score > 8", ctx));
        assertEquals(Boolean.TRUE, Expressions.eval("box.code == \"A\"", ctx));
        assertEquals(Boolean.TRUE, Expressions.eval(
                "user.vipLevel == \"GOLD\"\n    && order.amount >= 100",
                FactContext.of(Map.of("user", Map.of("vipLevel", "GOLD"), "order", Map.of("amount", 100)))));

        EvaluationException typeError = assertThrows(
                EvaluationException.class,
                () -> Expressions.eval("1 + \"a\"", FactContext.empty()));
        assertTrue(typeError.getMessage().contains("expects numbers"));
        EvaluationException zero = assertThrows(
                EvaluationException.class,
                () -> Expressions.eval("1 / 0", FactContext.empty()));
        assertEquals("division by zero", zero.detail());
        assertThrows(EvaluationException.class, () -> Expressions.eval("1 && true", FactContext.empty()));
        assertThrows(EvaluationException.class, () -> Expressions.eval("\"a\" > \"b\"", FactContext.empty()));
    }

    private static void assertDecimal(String expected, Object actual) {
        assertInstanceOf(BigDecimal.class, actual);
        assertEquals(0, new BigDecimal(expected).compareTo((BigDecimal) actual), () -> String.valueOf(actual));
    }

    public static final class Probe {
        private final boolean ok;

        Probe(boolean ok) {
            this.ok = ok;
        }

        public boolean ok() {
            return ok;
        }

        public String boom() {
            throw new IllegalStateException("boom");
        }
    }

    public static final class Member {
        private final String vipLevel;

        Member(String vipLevel) {
            this.vipLevel = vipLevel;
        }

        public String vipLevel() {
            return vipLevel;
        }

        public String city() {
            return null;
        }

        public int score() {
            return 9;
        }
    }

    public static final class Box {
        public String code;

        Box(String code) {
            this.code = code;
        }
    }
}
