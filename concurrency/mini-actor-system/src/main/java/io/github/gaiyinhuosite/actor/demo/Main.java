package io.github.gaiyinhuosite.actor.demo;

import io.github.gaiyinhuosite.actor.ActorRef;
import io.github.gaiyinhuosite.actor.ActorSystem;
import io.github.gaiyinhuosite.actor.Props;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Four accounts move money at the same time. Debits on one account stay ordered; different
 * accounts run on different dispatcher threads and meet on a barrier so the overlap is visible.
 * A transfer that does not fit is rejected and the account resumes with its balance unchanged.
 *
 * <p>Usage: {@code mvn -q -DskipTests compile exec:java}
 */
public final class Main {

    private static final long OPENING = 100L;
    private static final Duration TIMEOUT = Duration.ofSeconds(5);
    private static final List<Move> MOVES = List.of(
            new Move("alice", "bob", 60),
            new Move("cara", "dave", 50),
            new Move("bob", "dave", 30));

    private Main() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 0) {
            throw new IllegalArgumentException("usage: Main");
        }
        System.out.print(run());
    }

    public static String run() throws Exception {
        ConcurrentLinkedQueue<String> workers = new ConcurrentLinkedQueue<>();
        AtomicInteger deadLetters = new AtomicInteger();
        CyclicBarrier barrier = new CyclicBarrier(MOVES.size());
        try (ActorSystem system = ActorSystem.create("bank", 4)) {
            system.subscribeDeadLetters(letter -> deadLetters.incrementAndGet());
            Map<String, ActorRef<Account.Command>> accounts = open(system);
            // Submit every transfer before waiting. The barrier needs all three actors inside
            // onReceive at once; joining inside this loop would deadlock.
            List<CompletableFuture<Long>> inflight = new ArrayList<>();
            for (Move move : MOVES) {
                Account.Transfer transfer = new Account.Transfer(
                        accounts.get(move.to), move.amount, barrier, workers);
                inflight.add(accounts.get(move.from).ask(transfer, TIMEOUT));
            }
            for (CompletableFuture<Long> future : inflight) {
                future.get(5, TimeUnit.SECONDS);
            }
            rejectOverdraft(accounts);
            Map<String, Long> closing = balances(accounts);
            return format(system.parallelism(), closing, Set.copyOf(workers).size(), deadLetters.get());
        }
    }

    private static Map<String, ActorRef<Account.Command>> open(ActorSystem system) {
        Map<String, ActorRef<Account.Command>> accounts = new LinkedHashMap<>();
        for (String name : List.of("alice", "bob", "cara", "dave")) {
            accounts.put(name, system.actorOf(Props.create(() -> new Account(OPENING)), name));
        }
        return accounts;
    }

    private static void rejectOverdraft(Map<String, ActorRef<Account.Command>> accounts) throws Exception {
        try {
            accounts.get("alice")
                    .ask(new Account.Transfer(accounts.get("bob"), 1_000L, null, null), TIMEOUT)
                    .get(5, TimeUnit.SECONDS);
        } catch (ExecutionException ex) {
            if (ex.getCause() instanceof Account.InsufficientFundsException) {
                return;
            }
            throw ex;
        }
        throw new IllegalStateException("expected the overdraft to be rejected");
    }

    private static Map<String, Long> balances(Map<String, ActorRef<Account.Command>> accounts) throws Exception {
        Map<String, Long> closing = new LinkedHashMap<>();
        for (Map.Entry<String, ActorRef<Account.Command>> entry : accounts.entrySet()) {
            CompletableFuture<Long> balance = entry.getValue().ask(new Account.Balance(), TIMEOUT);
            closing.put(entry.getKey(), balance.get(5, TimeUnit.SECONDS));
        }
        return closing;
    }

    private static String format(int parallelism, Map<String, Long> closing, int workers, int deadLetters) {
        StringBuilder out = new StringBuilder();
        out.append(String.format(Locale.ROOT,
                "mini-actor bank  parallelism=%d  accounts=%d  transfers=%d  rejected=1%n",
                parallelism, closing.size(), MOVES.size()));
        for (Move move : MOVES) {
            out.append(String.format(Locale.ROOT, "%s -> %s %d%n", move.from, move.to, move.amount));
        }
        out.append("rejected alice -> bob 1000\n");
        long total = 0L;
        for (Map.Entry<String, Long> entry : closing.entrySet()) {
            out.append(String.format(Locale.ROOT, "%s %d -> %d%n", entry.getKey(), OPENING, entry.getValue()));
            total += entry.getValue();
        }
        long openingTotal = OPENING * closing.size();
        out.append(String.format(Locale.ROOT, "total %d -> %d  conserved=%s%n",
                openingTotal, total, openingTotal == total));
        out.append(String.format(Locale.ROOT, "workers=%d%n", workers));
        out.append(String.format(Locale.ROOT, "deadLetters=%d%n", deadLetters));
        return out.toString();
    }

    private record Move(String from, String to, long amount) {
    }
}
