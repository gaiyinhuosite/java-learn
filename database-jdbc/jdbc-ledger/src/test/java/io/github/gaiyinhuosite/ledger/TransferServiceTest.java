package io.github.gaiyinhuosite.ledger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

class TransferServiceTest {

    private static final AtomicInteger DATABASES = new AtomicInteger();

    @Test
    void transferMovesCentsAndWritesBothEntries() {
        try (Ledger ledger = open()) {
            ledger.openAccount("cash", 1_000);
            ledger.openAccount("rent", 0);

            TransferResult result = ledger.transfer("cash", "rent", 400, "rent-1");

            assertFalse(result.replayed());
            assertEquals(400, result.amountCents());
            assertEquals("cash", result.fromAccount());
            assertEquals("rent", result.toAccount());
            assertEquals(600, balance(ledger, "cash"));
            assertEquals(400, balance(ledger, "rent"));
            assertEquals(1_000, ledger.balances().get(0).openingBalanceCents());
            assertEquals(1_000, ledger.totalBalanceCents());

            List<LedgerEntry> cashEntries = ledger.entries("cash");
            List<LedgerEntry> rentEntries = ledger.entries("rent");
            assertEquals(List.of(-400L), amounts(cashEntries));
            assertEquals(List.of(400L), amounts(rentEntries));
            assertEquals(result.transferId(), cashEntries.get(0).transferId());
            assertEquals(cashEntries.get(0).transferId(), rentEntries.get(0).transferId());
            assertEquals(cashEntries.get(0).createdAtEpochMs(), rentEntries.get(0).createdAtEpochMs());
            assertEquals(0, cashEntries.get(0).amountCents() + rentEntries.get(0).amountCents());
            ledger.checkInvariant();
        }
    }

    @Test
    void preparedStatementsKeepQuotesInsideNames() {
        try (Ledger ledger = open()) {
            ledger.openAccount("a'b", 100);
            ledger.openAccount("c;drop", 0);
            ledger.transfer("a'b", "c;drop", 40, "quote");
            assertEquals(60, balance(ledger, "a'b"));
            assertEquals(40, balance(ledger, "c;drop"));
            ledger.checkInvariant();
        }
    }

    @Test
    void insufficientFundsLeavesBalancesUntouched() {
        try (Ledger ledger = open()) {
            ledger.openAccount("cash", 100);
            ledger.openAccount("rent", 40);

            LedgerException failure = assertThrows(
                    LedgerException.class, () -> ledger.transfer("cash", "rent", 101, "later"));
            assertEquals(LedgerError.INSUFFICIENT_FUNDS, failure.error());
            assertEquals(100, balance(ledger, "cash"));
            assertEquals(40, balance(ledger, "rent"));
            assertTrue(ledger.entries("cash").isEmpty());
            assertTrue(ledger.entries("rent").isEmpty());
            ledger.checkInvariant();

            TransferResult retry = ledger.transfer("cash", "rent", 50, "later");
            assertFalse(retry.replayed());
            assertEquals(50, balance(ledger, "cash"));
            assertEquals(90, balance(ledger, "rent"));
            ledger.checkInvariant();
        }
    }

    @Test
    void failureAfterWritingRollsTheTransactionBack() {
        AtomicBoolean fail = new AtomicBoolean(true);
        try (Ledger ledger = open(2, Duration.ofSeconds(5), () -> {
            if (fail.compareAndSet(true, false)) {
                throw new IllegalStateException("disk");
            }
        })) {
            ledger.openAccount("cash", 1_000);
            ledger.openAccount("rent", 0);

            assertThrows(IllegalStateException.class, () -> ledger.transfer("cash", "rent", 250, "disk"));
            assertEquals(1_000, balance(ledger, "cash"));
            assertEquals(0, balance(ledger, "rent"));
            assertTrue(ledger.entries("cash").isEmpty());
            ledger.checkInvariant();

            TransferResult retry = ledger.transfer("cash", "rent", 250, "disk");
            assertFalse(retry.replayed());
            assertEquals(750, balance(ledger, "cash"));
            assertEquals(250, balance(ledger, "rent"));
            ledger.checkInvariant();
        }
    }

    @Test
    void sameIdempotencyKeyDoesNotMoveMoneyTwice() {
        try (Ledger ledger = open()) {
            ledger.openAccount("cash", 1_000);
            ledger.openAccount("rent", 0);

            TransferResult first = ledger.transfer("cash", "rent", 100, "same");
            TransferResult second = ledger.transfer("cash", "rent", 100, "same");

            assertFalse(first.replayed());
            assertTrue(second.replayed());
            assertEquals(first.transferId(), second.transferId());
            assertEquals(900, balance(ledger, "cash"));
            assertEquals(100, balance(ledger, "rent"));
            assertEquals(1, ledger.entries("cash").size());
            ledger.checkInvariant();
        }
    }

    @Test
    void sameKeyWithDifferentArgumentsIsRejected() {
        try (Ledger ledger = open()) {
            ledger.openAccount("cash", 1_000);
            ledger.openAccount("rent", 0);
            ledger.openAccount("food", 0);
            ledger.transfer("cash", "rent", 100, "same");

            LedgerException amount = assertThrows(
                    LedgerException.class, () -> ledger.transfer("cash", "rent", 200, "same"));
            assertEquals(LedgerError.IDEMPOTENCY_CONFLICT, amount.error());
            LedgerException other = assertThrows(
                    LedgerException.class, () -> ledger.transfer("cash", "food", 100, "same"));
            assertEquals(LedgerError.IDEMPOTENCY_CONFLICT, other.error());

            assertEquals(900, balance(ledger, "cash"));
            assertEquals(100, balance(ledger, "rent"));
            assertEquals(0, balance(ledger, "food"));
            ledger.checkInvariant();
        }
    }

    @Test
    void rejectsInvalidTransfers() {
        try (Ledger ledger = open()) {
            ledger.openAccount("cash", 500);
            ledger.openAccount("rent", 0);

            LedgerException zero = assertThrows(
                    LedgerException.class, () -> ledger.transfer("cash", "rent", 0, "k"));
            assertEquals(LedgerError.INVALID_AMOUNT, zero.error());
            LedgerException negative = assertThrows(
                    LedgerException.class, () -> ledger.transfer("cash", "rent", -5, "k"));
            assertEquals(LedgerError.INVALID_AMOUNT, negative.error());
            LedgerException same = assertThrows(
                    LedgerException.class, () -> ledger.transfer("cash", "cash", 5, "k"));
            assertEquals(LedgerError.SAME_ACCOUNT, same.error());
            LedgerException missing = assertThrows(
                    LedgerException.class, () -> ledger.transfer("cash", "nope", 5, "k"));
            assertEquals(LedgerError.ACCOUNT_NOT_FOUND, missing.error());
            assertThrows(IllegalArgumentException.class, () -> ledger.transfer("cash", "rent", 5, " "));
            assertThrows(IllegalArgumentException.class, () -> ledger.transfer("cash", "rent", 5, "k".repeat(129)));
            assertThrows(NullPointerException.class, () -> ledger.transfer("cash", "rent", 5, null));
            LedgerException negativeOpening = assertThrows(
                    LedgerException.class, () -> ledger.openAccount("debt", -1));
            assertEquals(LedgerError.INVALID_AMOUNT, negativeOpening.error());
            LedgerException duplicate = assertThrows(
                    LedgerException.class, () -> ledger.openAccount("cash", 1));
            assertEquals(LedgerError.ACCOUNT_EXISTS, duplicate.error());

            assertEquals(500, balance(ledger, "cash"));
            assertEquals(0, balance(ledger, "rent"));
            assertTrue(ledger.entries("cash").isEmpty());
            ledger.checkInvariant();
        }
    }

    @Test
    void balanceOverflowDoesNotPost() {
        try (Ledger ledger = open()) {
            ledger.openAccount("cash", 100);
            ledger.openAccount("full", Long.MAX_VALUE - 10);

            LedgerException overflow = assertThrows(
                    LedgerException.class, () -> ledger.transfer("cash", "full", 50, "overflow"));
            assertEquals(LedgerError.BALANCE_OVERFLOW, overflow.error());
            assertEquals(100, balance(ledger, "cash"));
            assertEquals(Long.MAX_VALUE - 10, balance(ledger, "full"));
            assertTrue(ledger.entries("cash").isEmpty());
            ledger.checkInvariant();
            LedgerException sum = assertThrows(LedgerException.class, ledger::totalBalanceCents);
            assertEquals(LedgerError.BALANCE_OVERFLOW, sum.error());
        }
    }

    @Test
    void emptyLedgerSatisfiesTheInvariant() {
        try (Ledger ledger = open()) {
            assertEquals(0, ledger.totalBalanceCents());
            assertTrue(ledger.balances().isEmpty());
            ledger.checkInvariant();
        }
    }

    @Test
    void migrationCanRunAgainWithoutWipingBalances() {
        JdbcSettings settings = memorySettings();
        try (Ledger first = Ledger.open(settings, 1, Duration.ofSeconds(5))) {
            first.openAccount("cash", 70);
        }
        try (Ledger second = Ledger.open(settings, 1, Duration.ofSeconds(5))) {
            assertEquals(70, balance(second, "cash"));
            second.checkInvariant();
        }
    }

    @Test
    void fileModeKeepsAccountsAfterThePoolCloses() throws Exception {
        Path dir = Files.createTempDirectory("jdbc-ledger");
        JdbcSettings settings = new JdbcSettings(
                "jdbc:h2:file:" + dir.resolve("books") + ";LOCK_TIMEOUT=10000", "sa", "");
        try {
            try (Ledger first = Ledger.open(settings, 1, Duration.ofSeconds(5))) {
                first.openAccount("cash", 15);
            }
            try (Ledger second = Ledger.open(settings, 1, Duration.ofSeconds(5))) {
                assertEquals(15, balance(second, "cash"));
                second.checkInvariant();
            }
        } finally {
            deleteTree(dir);
        }
    }

    @Test
    @Timeout(30)
    void oppositeTransfersDoNotDeadlock() throws Exception {
        try (Ledger ledger = open(2, Duration.ofSeconds(5), null)) {
            ledger.openAccount("a", 10_000);
            ledger.openAccount("b", 10_000);
            int each = 150;
            ExecutorService workers = Executors.newFixedThreadPool(2);
            try {
                CountDownLatch start = new CountDownLatch(1);
                List<Future<Integer>> futures = List.of(
                        submitTransfers(workers, ledger, start, "a", "b", each, "ab"),
                        submitTransfers(workers, ledger, start, "b", "a", each, "ba"));
                start.countDown();
                int posted = 0;
                for (Future<Integer> future : futures) {
                    posted += future.get(20, TimeUnit.SECONDS);
                }
                assertEquals(each * 2, posted);
                assertEquals(20_000, ledger.totalBalanceCents());
                assertEquals(each * 2, ledger.entries("a").size());
                assertEquals(each * 2, ledger.entries("b").size());
                ledger.checkInvariant();
            } finally {
                shutdown(workers);
            }
        }
    }

    @Test
    @Timeout(30)
    void eightThreadsConserveMoney() throws Exception {
        try (Ledger ledger = open(4, Duration.ofSeconds(5), null)) {
            String[] names = {"a", "b", "c", "d"};
            long opening = 20_000;
            for (String name : names) {
                ledger.openAccount(name, opening);
            }
            int threads = 8;
            int perThread = 40;
            ExecutorService workers = Executors.newFixedThreadPool(threads);
            try {
                CountDownLatch start = new CountDownLatch(1);
                List<Future<Integer>> futures = new ArrayList<>();
                for (int thread = 0; thread < threads; thread++) {
                    int seed = thread;
                    futures.add(workers.submit(() -> {
                        start.await();
                        Random random = new Random(20261207L + seed);
                        int posted = 0;
                        for (int n = 0; n < perThread; n++) {
                            int from = random.nextInt(names.length);
                            int to = random.nextInt(names.length - 1);
                            if (to >= from) {
                                to++;
                            }
                            long amount = 1 + random.nextInt(300);
                            try {
                                ledger.transfer(names[from], names[to], amount, "t" + seed + "-" + n);
                                posted++;
                            } catch (LedgerException ex) {
                                if (ex.error() != LedgerError.INSUFFICIENT_FUNDS) {
                                    throw ex;
                                }
                            }
                        }
                        return posted;
                    }));
                }
                start.countDown();
                int posted = 0;
                for (Future<Integer> future : futures) {
                    posted += future.get(20, TimeUnit.SECONDS);
                }
                assertTrue(posted > 20, "posted " + posted);
                assertEquals(opening * names.length, ledger.totalBalanceCents());
                for (Account account : ledger.balances()) {
                    assertTrue(account.balanceCents() >= 0, account.name());
                }
                ledger.checkInvariant();
                ledger.transfer("a", "b", 1, "after-join");
                ledger.checkInvariant();
            } finally {
                shutdown(workers);
            }
        }
    }

    @Test
    @Timeout(30)
    void sameKeyFromEightThreadsPostsOnce() throws Exception {
        try (Ledger ledger = open(8, Duration.ofSeconds(5), null)) {
            ledger.openAccount("cash", 5_000);
            ledger.openAccount("rent", 0);
            List<TransferResult> results = race(ledger, 8, () -> ledger.transfer("cash", "rent", 100, "once"));
            assertEquals(1, results.stream().filter(result -> !result.replayed()).count());
            long id = results.get(0).transferId();
            for (TransferResult result : results) {
                assertEquals(id, result.transferId());
                assertEquals(100, result.amountCents());
            }
            assertEquals(4_900, balance(ledger, "cash"));
            assertEquals(100, balance(ledger, "rent"));
            assertEquals(1, ledger.entries("cash").size());
            ledger.checkInvariant();
        }
    }

    @Test
    @Timeout(30)
    void sameKeyOnDisjointAccountsChargesOnlyOnce() throws Exception {
        try (Ledger ledger = open(8, Duration.ofSeconds(5), null)) {
            ledger.openAccount("a", 1_000);
            ledger.openAccount("b", 0);
            ledger.openAccount("c", 1_000);
            ledger.openAccount("d", 0);
            ExecutorService workers = Executors.newFixedThreadPool(8);
            try {
                CountDownLatch start = new CountDownLatch(1);
                List<Future<TransferResult>> futures = new ArrayList<>();
                for (int i = 0; i < 4; i++) {
                    futures.add(workers.submit(() -> {
                        start.await();
                        return ledger.transfer("a", "b", 100, "once");
                    }));
                    futures.add(workers.submit(() -> {
                        start.await();
                        return ledger.transfer("c", "d", 100, "once");
                    }));
                }
                start.countDown();
                List<TransferResult> posted = new ArrayList<>();
                int conflicts = 0;
                for (Future<TransferResult> future : futures) {
                    try {
                        posted.add(future.get(20, TimeUnit.SECONDS));
                    } catch (ExecutionException ex) {
                        if (ex.getCause() instanceof LedgerException ledgerException
                                && ledgerException.error() == LedgerError.IDEMPOTENCY_CONFLICT) {
                            conflicts++;
                        } else {
                            throw ex;
                        }
                    }
                }
                assertEquals(4, posted.size());
                assertEquals(4, conflicts);
                assertEquals(1, posted.stream().filter(result -> !result.replayed()).count());
                String winner = posted.get(0).fromAccount();
                for (TransferResult result : posted) {
                    assertEquals(winner, result.fromAccount());
                    assertEquals(posted.get(0).transferId(), result.transferId());
                }
                long movedToB = balance(ledger, "b");
                long movedToD = balance(ledger, "d");
                assertEquals(100, movedToB + movedToD);
                assertTrue(movedToB == 100 || movedToD == 100);
                assertEquals(2_000, ledger.totalBalanceCents());
                ledger.checkInvariant();
            } finally {
                shutdown(workers);
            }
        }
    }

    private static Future<Integer> submitTransfers(
            ExecutorService workers, Ledger ledger, CountDownLatch start, String from, String to, int count, String prefix) {
        return workers.submit(() -> {
            start.await();
            for (int n = 0; n < count; n++) {
                ledger.transfer(from, to, 1, prefix + "-" + n);
            }
            return count;
        });
    }

    private static List<TransferResult> race(Ledger ledger, int threads, TransferCall call) throws Exception {
        ExecutorService workers = Executors.newFixedThreadPool(threads);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<TransferResult>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(workers.submit(() -> {
                    start.await();
                    return call.run();
                }));
            }
            start.countDown();
            List<TransferResult> results = new ArrayList<>();
            for (Future<TransferResult> future : futures) {
                results.add(future.get(20, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            shutdown(workers);
        }
    }

    private static void shutdown(ExecutorService workers) throws InterruptedException {
        workers.shutdownNow();
        assertTrue(workers.awaitTermination(5, TimeUnit.SECONDS));
    }

    private static void deleteTree(Path dir) throws Exception {
        List<Path> paths = new ArrayList<>();
        try (Stream<Path> files = Files.walk(dir)) {
            files.forEach(paths::add);
        }
        paths.sort(Comparator.reverseOrder());
        for (Path path : paths) {
            Files.deleteIfExists(path);
        }
    }

    private static List<Long> amounts(List<LedgerEntry> entries) {
        List<Long> amounts = new ArrayList<>();
        for (LedgerEntry entry : entries) {
            amounts.add(entry.amountCents());
        }
        return amounts;
    }

    private static long balance(Ledger ledger, String name) {
        for (Account account : ledger.balances()) {
            if (account.name().equals(name)) {
                return account.balanceCents();
            }
        }
        throw new AssertionError("missing account " + name);
    }

    private static Ledger open() {
        return open(4, Duration.ofSeconds(5), null);
    }

    private static Ledger open(int poolSize, Duration timeout, Runnable beforeCommit) {
        return Ledger.open(memorySettings(), poolSize, timeout, beforeCommit);
    }

    private static JdbcSettings memorySettings() {
        int id = DATABASES.incrementAndGet();
        return new JdbcSettings(
                "jdbc:h2:mem:ledger" + id + ";DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000", "sa", "");
    }

    @FunctionalInterface
    private interface TransferCall {
        TransferResult run() throws Exception;
    }
}
