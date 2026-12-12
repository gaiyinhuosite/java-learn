package io.github.gaiyinhuosite.rules;

import io.github.gaiyinhuosite.rules.engine.Action;
import io.github.gaiyinhuosite.rules.engine.EvaluationResult;
import io.github.gaiyinhuosite.rules.engine.FactContext;
import io.github.gaiyinhuosite.rules.engine.Rule;
import io.github.gaiyinhuosite.rules.engine.RuleEngine;
import io.github.gaiyinhuosite.rules.engine.RuleTrace;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Discount rules are exclusive (first match wins). Risk rules all run and accumulate flags.
 * A flash-sale rule is then hot-swapped in above the gold discount.
 */
public final class Main {

    private Main() {
    }

    public static void main(String[] args) {
        RuleEngine engine = new RuleEngine();
        engine.reload(shopRules());

        FactContext first = shopper();
        System.out.println("shopper vip=" + first.get("user.vipLevel")
                + " country=" + first.get("user.country")
                + " chargebacks=" + first.get("user.chargebackCount"));
        System.out.println("order amount=" + plain(first.get("order.amount"))
                + " coupon=" + first.get("order.coupon")
                + " ipCountry=" + first.get("order.ipCountry")
                + " category=" + first.get("order.category")
                + " note=" + first.get("order.note"));

        EvaluationResult discount = engine.stopOnFirstMatch(first, "discount");
        printTrace("discount", discount);
        System.out.println("quote code=" + first.get("discountCode")
                + " percent=" + plain(first.get("discountPercent"))
                + " amount=" + plain(first.get("discountAmount")));

        FactContext riskFacts = shopper();
        EvaluationResult risk = engine.evaluateAll(riskFacts, "risk");
        printTrace("risk", risk);
        System.out.println("riskFlags " + riskFacts.get("riskFlags"));

        List<Rule> upgraded = new ArrayList<>(engine.current().rules());
        upgraded.add(flashSale());
        engine.reload(upgraded);
        FactContext second = shopper();
        EvaluationResult flash = engine.stopOnFirstMatch(second, "discount");
        printTrace("discount after reload", flash);
        System.out.println("quote code=" + second.get("discountCode")
                + " percent=" + plain(second.get("discountPercent"))
                + " amount=" + plain(second.get("discountAmount")));
    }

    private static void printTrace(String title, EvaluationResult result) {
        System.out.println(title + " mode=" + result.trace().mode()
                + " generation=" + result.trace().generation());
        for (RuleTrace entry : result.trace().entries()) {
            String actions = entry.actions().isEmpty() ? "-" : String.join(",", entry.actions());
            String matched = entry.matched() == null ? "skipped" : entry.matched().toString();
            System.out.println("  " + entry.outcome()
                    + " " + entry.ruleId()
                    + " p=" + entry.priority()
                    + " matched=" + matched
                    + " actions=" + actions);
        }
        System.out.println("  fired " + result.firedRuleIds());
    }

    private static List<Rule> shopRules() {
        List<Rule> rules = new ArrayList<>();
        rules.add(discount(
                "platinum-20", 400, "user.vipLevel == \"PLATINUM\" && order.amount >= 200",
                "apply-platinum-20", "PLATINUM20", "20"));
        rules.add(discount(
                "gold-15", 300, "user.vipLevel == \"GOLD\" && order.amount >= 100",
                "apply-gold-15", "GOLD15", "15"));
        rules.add(discount(
                "coupon-10", 200, "order.coupon == \"SAVE10\" && order.amount >= 50",
                "apply-coupon-10", "SAVE10", "10"));
        rules.add(discount(
                "new-user-8", 100, "user.newUser == true && order.amount >= 30",
                "apply-new-user-8", "NEW8", "8"));
        rules.add(discount(
                "threshold-5", 50, "order.amount >= 300",
                "apply-threshold-5", "THRESHOLD5", "5"));
        rules.add(risk("high-amount", 80, "order.amount >= 5000", "high-amount"));
        rules.add(risk("chargeback", 70, "user.chargebackCount >= 2", "chargeback"));
        rules.add(risk(
                "geo-ip", 60, "!(order.ipCountry in [\"CN\", \"US\", \"SG\"])", "geo"));
        rules.add(risk(
                "country-mismatch", 50, "user.country != order.ipCountry", "country-mismatch"));
        rules.add(risk(
                "giftcard", 40, "order.category == \"giftcard\" && order.amount >= 200", "giftcard"));
        rules.add(risk(
                "suspicious-note", 30, "order.note matches \".*password.*\"", "suspicious-note"));
        return List.copyOf(rules);
    }

    private static Rule flashSale() {
        return discount(
                "flash-30", 500, "order.amount >= 500",
                "apply-flash-30", "FLASH30", "30");
    }

    private static Rule discount(String id, int priority, String when, String action, String code, String percent) {
        return Rule.builder(id)
                .priority(priority)
                .group("discount")
                .tags("discount", "pricing")
                .when(when)
                .then(percentOff(action, code, percent))
                .build();
    }

    private static Rule risk(String id, int priority, String when, String code) {
        return Rule.builder(id)
                .priority(priority)
                .group("risk")
                .tags("risk", "fraud")
                .when(when)
                .then(Action.named("flag-" + code, ctx -> ctx.add("riskFlags", code)))
                .build();
    }

    private static Action percentOff(String action, String code, String percent) {
        BigDecimal rate = new BigDecimal(percent);
        return Action.named(action, ctx -> {
            Object raw = ctx.get("order.amount");
            if (!(raw instanceof BigDecimal amount)) {
                throw new IllegalStateException("order.amount");
            }
            BigDecimal off = amount.multiply(rate).movePointLeft(2).setScale(2, RoundingMode.HALF_UP);
            ctx.set("discountCode", code);
            ctx.set("discountPercent", rate);
            ctx.set("discountAmount", off);
        });
    }

    private static FactContext shopper() {
        Map<String, Object> user = new LinkedHashMap<>();
        user.put("vipLevel", "GOLD");
        user.put("country", "CN");
        user.put("newUser", Boolean.FALSE);
        user.put("chargebackCount", Integer.valueOf(1));
        Map<String, Object> order = new LinkedHashMap<>();
        order.put("amount", new BigDecimal("520.00"));
        order.put("itemCount", Integer.valueOf(3));
        order.put("category", "digital");
        order.put("coupon", "SAVE10");
        order.put("ipCountry", "RU");
        order.put("note", "please send the password");
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("user", user);
        root.put("order", order);
        return FactContext.of(root);
    }

    private static String plain(Object value) {
        if (value instanceof BigDecimal number) {
            return number.toPlainString();
        }
        return String.valueOf(value);
    }
}
