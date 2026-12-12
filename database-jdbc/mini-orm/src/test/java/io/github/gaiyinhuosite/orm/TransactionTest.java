package io.github.gaiyinhuosite.orm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

class TransactionTest {

    @Test
    void rollbackUndoesTheCallersOwnWriteAndTheNextTransactionCanProceed() throws Exception {
        try (MiniSession session = TestSessions.open(1, 2, Duration.ofSeconds(3))) {
            GenericRepository<Note, Long> notes = notes(session);
            try {
                session.transactions().executeInTransaction(() -> {
                    notes.insert(Note.note("hidden", "hidden"));
                    assertEquals(1L, notes.count());
                    try (Connection other = session.pool().borrow();
                            Statement statement = other.createStatement();
                            ResultSet rows = statement.executeQuery("SELECT COUNT(*) FROM \"notes\"")) {
                        assertTrue(rows.next());
                        assertEquals(0, rows.getInt(1));
                    }
                    throw new IllegalStateException("rollback");
                });
                fail("transaction should roll back");
            } catch (IllegalStateException expected) {
                assertEquals("rollback", expected.getMessage());
            }
            assertEquals(0L, notes.count());
            notes.insert(Note.note("after", "after"));
            assertEquals(1L, notes.count());
            assertEquals("after", notes.findAll().get(0).body);
        }
    }

    @Test
    void nestedSavepointDropsOnlyTheInnerWrite() {
        try (MiniSession session = TestSessions.open()) {
            GenericRepository<Note, Long> notes = notes(session);
            session.transactions().executeInTransaction(() -> {
                notes.insert(Note.note("outer", "outer"));
                try {
                    session.transactions().executeInTransaction(() -> {
                        notes.insert(Note.note("inner", "inner"));
                        assertEquals(2L, notes.count());
                        throw new IllegalStateException("drop inner");
                    });
                    fail("nested work should throw");
                } catch (IllegalStateException expected) {
                    assertEquals("drop inner", expected.getMessage());
                }
                assertEquals(1L, notes.count());
                assertEquals("outer", notes.findAll().get(0).body);
                return null;
            });
            assertEquals(1L, notes.count());
            assertEquals("outer", notes.findById(notes.findAll().get(0).id).orElseThrow().body);
        }
    }

    @Test
    void outerRollbackUndoesNestedWorkThatAlreadyReleasedItsSavepoint() {
        try (MiniSession session = TestSessions.open()) {
            GenericRepository<Note, Long> notes = notes(session);
            IllegalStateException failure = assertThrows(IllegalStateException.class, () -> {
                session.transactions().executeInTransaction(() -> {
                    notes.insert(Note.note("outer", "outer"));
                    session.transactions().executeInTransaction(() -> {
                        notes.insert(Note.note("inner", "inner"));
                        return null;
                    });
                    assertEquals(2L, notes.count());
                    throw new IllegalStateException("drop all");
                });
            });
            assertEquals("drop all", failure.getMessage());
            assertEquals(0L, notes.count());
        }
    }

    @Test
    void nestedAndOuterCommitAreBothVisible() {
        try (MiniSession session = TestSessions.open()) {
            GenericRepository<Note, Long> notes = notes(session);
            session.transactions().executeInTransaction(() -> {
                notes.insert(Note.note("outer", "outer"));
                session.transactions().executeInTransaction(() -> {
                    notes.insert(Note.note("inner", "inner"));
                    return null;
                });
                return null;
            });
            assertEquals(2L, notes.count());
            assertEquals(List.of("inner", "outer"), bodies(notes.findAll()));
        }
    }

    @Test
    void nestingStopsAtTheLimitAndAFullChainCommits() {
        try (MiniSession session = TestSessions.open()) {
            GenericRepository<Note, Long> notes = notes(session);
            assertEquals(TransactionManager.MAX_NESTING, nest(session, notes, 1, TransactionManager.MAX_NESTING));
            assertEquals(TransactionManager.MAX_NESTING, notes.count());
        }
        try (MiniSession session = TestSessions.open()) {
            GenericRepository<Note, Long> notes = notes(session);
            IllegalStateException failure = assertThrows(
                    IllegalStateException.class,
                    () -> nest(session, notes, 1, TransactionManager.MAX_NESTING + 1));
            assertTrue(failure.getMessage().contains(Integer.toString(TransactionManager.MAX_NESTING)));
            assertEquals(0L, notes.count());
        }
    }

    @Test
    void batchAndUniqueViolationInsideATransactionRollBackTheWholeUnit() {
        try (MiniSession session = TestSessions.open()) {
            GenericRepository<Note, Long> notes = notes(session);
            IllegalStateException rolled = assertThrows(IllegalStateException.class, () -> {
                session.transactions().executeInTransaction(() -> {
                    notes.insertBatch(List.of(Note.note("a", "a"), Note.note("b", "b"), Note.note("c", "c")));
                    assertEquals(3L, notes.count());
                    throw new IllegalStateException("undo");
                });
            });
            assertEquals("undo", rolled.getMessage());
            assertEquals(0L, notes.count());

            OrmException conflict = assertThrows(OrmException.class, () -> {
                session.transactions().executeInTransaction(() -> {
                    notes.insert(Note.note("kept-looking", "same"));
                    notes.insert(Note.note("duplicate", "same"));
                    return null;
                });
            });
            assertTrue(conflict.getCause() instanceof SQLException);
            assertEquals("23505", ((SQLException) conflict.getCause()).getSQLState());
            assertEquals(0L, notes.count());
        }
    }

    @Test
    void beginningATransactionTimesOutWhenThePoolIsExhausted() throws Exception {
        try (MiniSession session = TestSessions.open(1, 1, Duration.ofMillis(200))) {
            GenericRepository<Note, Long> notes = notes(session);
            Connection held = session.pool().borrow();
            try {
                assertThrows(
                        PoolTimeoutException.class, () -> session.transactions().executeInTransaction(() -> null));
            } finally {
                held.close();
            }
            notes.insert(Note.note("after", "after"));
            assertEquals(1L, notes.count());
        }
    }

    @Test
    @Timeout(30)
    void concurrentTransactionsCommitAndRollBackIndependently() throws Exception {
        try (MiniSession session = TestSessions.open(1, 2, Duration.ofSeconds(5))) {
            GenericRepository<Note, Long> notes = notes(session);
            CountDownLatch inserted = new CountDownLatch(2);
            CountDownLatch release = new CountDownLatch(1);
            AtomicReference<Throwable> failure = new AtomicReference<>();
            Thread committer = new Thread(() -> {
                try {
                    session.transactions().executeInTransaction(() -> {
                        notes.insert(Note.note("kept", "kept"));
                        inserted.countDown();
                        assertTrue(release.await(5, TimeUnit.SECONDS));
                        return null;
                    });
                } catch (Throwable thrown) {
                    failure.compareAndSet(null, thrown);
                    inserted.countDown();
                }
            });
            Thread roller = new Thread(() -> {
                try {
                    session.transactions().executeInTransaction(() -> {
                        notes.insert(Note.note("dropped", "dropped"));
                        inserted.countDown();
                        assertTrue(release.await(5, TimeUnit.SECONDS));
                        throw new IllegalStateException("no");
                    });
                } catch (IllegalStateException expected) {
                    if (!"no".equals(expected.getMessage())) {
                        failure.compareAndSet(null, expected);
                    }
                } catch (Throwable thrown) {
                    failure.compareAndSet(null, thrown);
                    inserted.countDown();
                }
            });
            committer.start();
            roller.start();
            assertTrue(inserted.await(5, TimeUnit.SECONDS));
            release.countDown();
            committer.join(5_000);
            roller.join(5_000);
            assertFalse(committer.isAlive());
            assertFalse(roller.isAlive());
            assertNull(failure.get());
            assertEquals(1L, notes.count());
            assertEquals("kept", notes.findAll().get(0).body);
        }
    }

    private static GenericRepository<Note, Long> notes(MiniSession session) {
        GenericRepository<Note, Long> notes = session.repository(Note.class, Long.class);
        notes.createTableIfNotExists();
        return notes;
    }

    private static int nest(MiniSession session, GenericRepository<Note, Long> notes, int level, int target) {
        Integer reached = session.transactions().executeInTransaction(() -> {
            notes.insert(Note.note("n" + level, "sku-" + level));
            if (level == target) {
                return Integer.valueOf(level);
            }
            return Integer.valueOf(nest(session, notes, level + 1, target));
        });
        return reached.intValue();
    }

    private static List<String> bodies(List<Note> notes) {
        List<String> bodies = new ArrayList<>();
        for (Note note : notes) {
            bodies.add(note.body);
        }
        Collections.sort(bodies);
        return bodies;
    }
}
