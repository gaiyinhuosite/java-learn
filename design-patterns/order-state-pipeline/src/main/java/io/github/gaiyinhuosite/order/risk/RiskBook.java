package io.github.gaiyinhuosite.order.risk;

import io.github.gaiyinhuosite.order.OrderError;
import io.github.gaiyinhuosite.order.OrderException;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Blacklist plus a per-order cap and a per-buyer daily cap. Amounts are cents. A rejected check
 * does not move the daily counter. {@link #restore(String, long)} gives a cancelled or refunded
 * order its quota back.
 */
public final class RiskBook {

    private final ReentrantLock lock = new ReentrantLock();
    private final Set<String> blacklist;
    private final long perOrderLimitCents;
    private final long dailyLimitCents;
    private final Map<String, Long> used = new HashMap<>();

    public RiskBook(Set<String> blacklist, long perOrderLimitCents, long dailyLimitCents) {
        this.blacklist = Set.copyOf(Objects.requireNonNull(blacklist, "blacklist"));
        if (perOrderLimitCents < 0 || dailyLimitCents < 0) {
            throw new IllegalArgumentException("limit");
        }
        this.perOrderLimitCents = perOrderLimitCents;
        this.dailyLimitCents = dailyLimitCents;
    }

    public long perOrderLimitCents() {
        return perOrderLimitCents;
    }

    public long dailyLimitCents() {
        return dailyLimitCents;
    }

    public long used(String buyerId) {
        Objects.requireNonNull(buyerId, "buyerId");
        lock.lock();
        try {
            return used.getOrDefault(buyerId, 0L);
        } finally {
            lock.unlock();
        }
    }

    public void checkAndConsume(String buyerId, long payableCents) {
        Objects.requireNonNull(buyerId, "buyerId");
        if (payableCents < 0) {
            throw new OrderException(OrderError.INVALID_ARGUMENT, "invalid_amount", Long.toString(payableCents));
        }
        lock.lock();
        try {
            if (blacklist.contains(buyerId)) {
                throw new OrderException(OrderError.RISK_BLACKLISTED, "risk_blacklisted", buyerId);
            }
            if (payableCents > perOrderLimitCents) {
                throw new OrderException(
                        OrderError.RISK_ORDER_LIMIT,
                        "risk_order_limit",
                        payableCents + " > " + perOrderLimitCents);
            }
            long current = used.getOrDefault(buyerId, 0L);
            long next;
            try {
                next = Math.addExact(current, payableCents);
            } catch (ArithmeticException ex) {
                throw new OrderException(OrderError.RISK_DAILY_LIMIT, "risk_daily_limit", buyerId, ex);
            }
            if (next > dailyLimitCents) {
                throw new OrderException(
                        OrderError.RISK_DAILY_LIMIT, "risk_daily_limit", current + " + " + payableCents);
            }
            if (next == 0) {
                used.remove(buyerId);
            } else {
                used.put(buyerId, next);
            }
        } finally {
            lock.unlock();
        }
    }

    public void restore(String buyerId, long payableCents) {
        Objects.requireNonNull(buyerId, "buyerId");
        if (payableCents < 0) {
            throw new IllegalArgumentException("payableCents");
        }
        lock.lock();
        try {
            long current = used.getOrDefault(buyerId, 0L);
            if (payableCents > current) {
                throw new IllegalStateException("quota");
            }
            long next = current - payableCents;
            if (next == 0) {
                used.remove(buyerId);
            } else {
                used.put(buyerId, next);
            }
        } finally {
            lock.unlock();
        }
    }
}
