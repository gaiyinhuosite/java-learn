package io.github.gaiyinhuosite.actor.demo;

import io.github.gaiyinhuosite.actor.Actor;
import io.github.gaiyinhuosite.actor.ActorContext;
import io.github.gaiyinhuosite.actor.ActorRef;
import io.github.gaiyinhuosite.actor.SupervisorStrategy;
import java.util.Objects;
import java.util.Queue;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * A bank account. Deposits are {@code tell}. Transfers and balance queries are {@code ask}.
 * An overdraft throws and the actor {@link SupervisorStrategy#RESUME resumes}, so the balance
 * stays where it was. Concurrent transfers on different accounts run in parallel; one account
 * still applies its own messages one at a time.
 */
public final class Account implements Actor<Account.Command> {

    private long balance;

    public Account(long opening) {
        if (opening < 0) {
            throw new IllegalArgumentException("opening balance must be >= 0");
        }
        balance = opening;
    }

    @Override
    public SupervisorStrategy supervisorStrategy() {
        return SupervisorStrategy.RESUME;
    }

    @Override
    public void onReceive(ActorContext<Command> context, Command command) throws Exception {
        if (command instanceof Deposit deposit) {
            balance += deposit.amount();
        } else if (command instanceof Transfer transfer) {
            arrive(transfer);
            if (transfer.amount() > balance) {
                throw new InsufficientFundsException(transfer.amount(), balance);
            }
            balance -= transfer.amount();
            transfer.to().tell(new Deposit(transfer.amount()), context.self());
            context.reply(balance);
        } else if (command instanceof Balance) {
            context.reply(balance);
        } else {
            throw new IllegalArgumentException("unknown command " + command);
        }
    }

    private static void arrive(Transfer transfer)
            throws InterruptedException, BrokenBarrierException, TimeoutException {
        if (transfer.barrier() == null) {
            return;
        }
        transfer.threads().add(Thread.currentThread().getName());
        transfer.barrier().await(5, TimeUnit.SECONDS);
    }

    /** Messages this account understands. */
    public sealed interface Command permits Deposit, Transfer, Balance {
    }

    /** Adds funds. Send it with {@code tell}; it does not complete an ask. */
    public record Deposit(long amount) implements Command {
        public Deposit {
            if (amount <= 0) {
                throw new IllegalArgumentException("amount must be positive");
            }
        }
    }

    /**
     * Moves {@code amount} to {@code to} when the balance covers it. The reply is the balance
     * after the debit. {@code barrier} is optional and only used by the demo to show that several
     * accounts are inside {@code onReceive} together.
     */
    public record Transfer(ActorRef<Command> to, long amount, CyclicBarrier barrier, Queue<String> threads)
            implements Command {
        public Transfer {
            Objects.requireNonNull(to, "to");
            if (amount <= 0) {
                throw new IllegalArgumentException("amount must be positive");
            }
            if ((barrier == null) != (threads == null)) {
                throw new IllegalArgumentException("barrier and threads are set together");
            }
        }
    }

    /** Ask for the current balance. The reply is a {@code long}. */
    public record Balance() implements Command {
    }

    /** Thrown, and then resumed, when a transfer is larger than the balance. */
    public static final class InsufficientFundsException extends RuntimeException {

        private static final long serialVersionUID = 1L;

        private final long amount;
        private final long balance;

        public InsufficientFundsException(long amount, long balance) {
            super("insufficient funds: amount " + amount + " balance " + balance);
            this.amount = amount;
            this.balance = balance;
        }

        public long amount() {
            return amount;
        }

        public long balance() {
            return balance;
        }
    }
}
