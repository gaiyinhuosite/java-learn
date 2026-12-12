package io.github.gaiyinhuosite.orm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

class RepositoryTest {

    @Test
    void fullCrudBackfillsKeysAndSkipsUnmappedFields() {
        try (MiniSession session = TestSessions.open()) {
            GenericRepository<Note, Long> notes = session.repository(Note.class, Long.class);
            notes.createTableIfNotExists();
            assertTrue(notes.findAll().isEmpty());
            assertEquals(0L, notes.count());
            assertEquals(Optional.empty(), notes.findById(Long.valueOf(1L)));

            Note first = Note.note("alpha", "a");
            first.scratch = "local";
            first.position = 2;
            notes.insert(first);
            assertEquals(Long.valueOf(1L), first.id);
            assertEquals("local", first.scratch);

            Note loaded = notes.findById(first.id).orElseThrow();
            assertEquals("alpha", loaded.body);
            assertEquals(1, loaded.rank);
            assertEquals("a", loaded.sku);
            assertEquals(2, loaded.position);
            assertNull(loaded.remark);
            assertNull(loaded.scratch);

            loaded.body = "alpha-2";
            loaded.remark = "kept";
            assertEquals(1, notes.update(loaded));
            Note updated = notes.findById(first.id).orElseThrow();
            assertEquals("alpha-2", updated.body);
            assertEquals("kept", updated.remark);
            assertEquals(Long.valueOf(1L), updated.id);

            assertEquals(0, notes.update(new Note(Long.valueOf(99L), "missing", 1, "missing", 1)));
            assertEquals(0, notes.deleteById(Long.valueOf(99L)));
            assertEquals(1, notes.deleteById(first.id));
            assertEquals(0L, notes.count());
            assertEquals(Optional.empty(), notes.findById(first.id));

            notes.createTableIfNotExists();
            notes.insert(Note.note("still", "still"));
            notes.createTableIfNotExists();
            assertEquals(1L, notes.count());
        }
    }

    @Test
    void explicitIdsBatchInsertAndIntegerKeysRoundTrip() {
        try (MiniSession session = TestSessions.open()) {
            GenericRepository<Note, Long> notes = session.repository(Note.class, Long.class);
            notes.createTableIfNotExists();

            Note pinned = new Note(Long.valueOf(20L), "pinned", 3, "pinned", 4);
            notes.insert(pinned);
            Note generated = notes.insert(Note.note("next", "next"));
            assertEquals(Long.valueOf(20L), notes.findById(Long.valueOf(20L)).orElseThrow().id);
            assertTrue(generated.id != null && !generated.id.equals(Long.valueOf(20L)));

            List<Note> batch = notes.insertBatch(List.of(
                    Note.note("b1", "b1"),
                    Note.note("b2", "b2"),
                    Note.note("b3", "b3")));
            assertEquals(3, batch.size());
            Set<Long> ids = new HashSet<>();
            for (Note note : batch) {
                assertTrue(ids.add(note.id));
                assertEquals(note.body, notes.findById(note.id).orElseThrow().body);
            }
            assertEquals(List.of(), notes.insertBatch(List.of()));

            Note five = new Note(Long.valueOf(50L), "e1", 1, "e1", 1);
            Note six = new Note(Long.valueOf(60L), "e2", 1, "e2", 1);
            notes.insertBatch(List.of(five, six));
            assertEquals(Long.valueOf(50L), five.id);
            assertEquals("e2", notes.findById(Long.valueOf(60L)).orElseThrow().body);

            Note mixedA = Note.note("m1", "m1");
            Note mixedB = new Note(Long.valueOf(70L), "m2", 1, "m2", 1);
            assertThrows(IllegalArgumentException.class, () -> notes.insertBatch(List.of(mixedA, mixedB)));
            assertEquals(Optional.empty(), notes.findById(Long.valueOf(70L)));
            assertEquals(0L, notes.count(QueryBuilder.select(Note.class).whereEq("sku", "m1")));

            List<Note> byId = notes.findAll();
            long previous = Long.MIN_VALUE;
            for (Note note : byId) {
                assertTrue(note.id.longValue() > previous);
                previous = note.id.longValue();
            }

            GenericRepository<Widget, Integer> widgets = session.repository(Widget.class, Integer.class);
            widgets.createTableIfNotExists();
            Widget widget = new Widget();
            widget.name = "bolt";
            widgets.insert(widget);
            assertEquals(Integer.valueOf(1), widget.id);
            assertEquals("bolt", widgets.findById(widget.id).orElseThrow().name);

            assertThrows(IllegalArgumentException.class, () -> session.repository(Note.class, String.class));
            assertThrows(NullPointerException.class, () -> notes.insert(null));
            assertThrows(IllegalArgumentException.class, () -> notes.update(Note.note("no-id", "no-id")));
            assertThrows(NullPointerException.class, () -> notes.findById(null));
            assertThrows(NullPointerException.class, () -> notes.deleteById(null));
            assertThrows(NullPointerException.class, () -> notes.insertBatch(null));
        }
    }

    @Test
    void manualStringKeyAndReservedColumnNameRoundTrip() {
        try (MiniSession session = TestSessions.open()) {
            GenericRepository<Tag, String> tags = session.repository(Tag.class, String.class);
            tags.createTableIfNotExists();
            Tag tag = new Tag();
            tag.code = "sci-fi";
            tag.label = "Science fiction";
            tags.insert(tag);
            assertEquals("Science fiction", tags.findById("sci-fi").orElseThrow().label);
            tag.label = "SF";
            assertEquals(1, tags.update(tag));
            assertEquals("SF", tags.findById("sci-fi").orElseThrow().label);
            assertThrows(IllegalArgumentException.class, () -> tags.insert(new Tag()));

            GenericRepository<Note, Long> notes = session.repository(Note.class, Long.class);
            notes.createTableIfNotExists();
            Note note = Note.note("quoted", "quoted");
            note.position = 7;
            notes.insert(note);
            List<Note> found = notes.query(QueryBuilder.select(Note.class).whereEq("order", Integer.valueOf(7)));
            assertEquals(1, found.size());
            assertEquals(7, found.get(0).position);
        }
    }

    @Test
    void filtersPaginationAndCountIgnoreThePageWindow() {
        try (MiniSession session = TestSessions.open()) {
            GenericRepository<Note, Long> notes = session.repository(Note.class, Long.class);
            notes.createTableIfNotExists();
            for (int i = 1; i <= 5; i++) {
                Note note = new Note(null, "n" + i, i, "s" + i, i);
                if (i == 3) {
                    note.remark = null;
                } else {
                    note.remark = "r" + i;
                }
                notes.insert(note);
            }

            List<Note> page = notes.query(QueryBuilder.select(Note.class)
                    .whereGt("rank", Integer.valueOf(1))
                    .whereLt("rank", Integer.valueOf(5))
                    .orderBy("body", SortDirection.ASC)
                    .limit(1)
                    .offset(1));
            assertEquals(List.of("n3"), bodies(page));

            QueryBuilder ranked = QueryBuilder.select(Note.class)
                    .whereGt("rank", Integer.valueOf(1))
                    .orderBy("rank", SortDirection.DESC)
                    .limit(1)
                    .offset(0);
            assertEquals(1, notes.query(ranked).size());
            assertEquals(4L, notes.count(ranked));
            assertEquals(5L, notes.count());

            List<Note> liked = notes.query(QueryBuilder.select(Note.class).whereLike("body", "n%"));
            assertEquals(5, liked.size());
            List<Note> selected = notes.query(
                    QueryBuilder.select(Note.class).whereIn("sku", List.of("s1", "s4")).orderBy("sku"));
            assertEquals(List.of("s1", "s4"), skus(selected));
            assertEquals(List.of(), notes.query(QueryBuilder.select(Note.class).whereIn("sku", List.of())));

            List<Note> missingRemark = notes.query(QueryBuilder.select(Note.class).whereEq("remark", null));
            assertEquals(1, missingRemark.size());
            assertEquals("n3", missingRemark.get(0).body);
            assertNull(missingRemark.get(0).remark);

            assertEquals(
                    List.of(),
                    notes.query(QueryBuilder.select(Note.class).orderBy("body").limit(0)));
            List<Note> tail = notes.query(QueryBuilder.select(Note.class).orderBy("body").offset(4));
            assertEquals(List.of("n5"), bodies(tail));
            assertEquals(
                    List.of(),
                    notes.query(QueryBuilder.select(Note.class).orderBy("sku").limit(2).offset(20)));

            assertThrows(
                    IllegalArgumentException.class,
                    () -> notes.query(QueryBuilder.select(Tag.class)));
        }
    }

    @Test
    void valuesThatLookLikeSqlStayParameters() {
        try (MiniSession session = TestSessions.open()) {
            GenericRepository<Note, Long> notes = session.repository(Note.class, Long.class);
            notes.createTableIfNotExists();
            String evil = "Robert'); DROP TABLE notes;--";
            Note note = Note.note(evil, "evil");
            notes.insert(note);
            List<Note> found = notes.query(QueryBuilder.select(Note.class).whereEq("body", evil));
            assertEquals(1, found.size());
            assertEquals(evil, found.get(0).body);
            assertEquals(1L, notes.count());

            List<Note> injectedLike = notes.query(
                    QueryBuilder.select(Note.class).whereLike("body", "%' OR '1'='1"));
            assertEquals(List.of(), injectedLike);
            assertEquals(1L, notes.count());
            assertEquals(evil, notes.findById(note.id).orElseThrow().body);

            assertThrows(
                    IllegalArgumentException.class,
                    () -> notes.query(QueryBuilder.select(Note.class).whereEq("body; drop table notes", "x")));
        }
    }

    @Test
    void nullAndUniqueViolationsSurfaceAndDoNotDropEarlierAutocommitRows() {
        try (MiniSession session = TestSessions.open()) {
            GenericRepository<Note, Long> notes = session.repository(Note.class, Long.class);
            notes.createTableIfNotExists();
            notes.insert(Note.note("kept", "same"));
            Note blank = Note.note(null, "blank");
            assertThrows(OrmException.class, () -> notes.insert(blank));
            Note duplicate = Note.note("other", "same");
            OrmException conflict = assertThrows(OrmException.class, () -> notes.insert(duplicate));
            assertTrue(conflict.getCause() instanceof SQLException);
            assertEquals("23505", ((SQLException) conflict.getCause()).getSQLState());
            assertEquals(1L, notes.count());
            assertEquals("kept", notes.findAll().get(0).body);
        }
    }

    @Test
    void javaTimeNumbersEnumAndUuidRoundTrip() {
        try (MiniSession session = TestSessions.open()) {
            GenericRepository<Sample, Long> samples = session.repository(Sample.class, Long.class);
            samples.createTableIfNotExists();
            Sample full = new Sample();
            full.label = "full";
            full.qty = Integer.valueOf(3);
            full.active = Boolean.FALSE;
            full.flag = true;
            full.score = Double.valueOf(1.25d);
            full.amount = new BigDecimal("12.50");
            full.day = LocalDate.of(2024, 5, 6);
            full.stamp = LocalDateTime.of(2024, 5, 6, 7, 8, 9);
            full.seen = Instant.parse("2024-05-06T07:08:09.123Z");
            full.token = UUID.fromString("123e4567-e89b-12d3-a456-426614174000");
            full.color = Color.BLUE;
            full.rank = 4;
            full.scratch = "ignore-me";
            samples.insert(full);

            Sample empty = new Sample();
            empty.label = "empty";
            empty.qty = Integer.valueOf(0);
            empty.flag = false;
            empty.rank = 0;
            samples.insert(empty);

            Sample loaded = samples.findById(full.id).orElseThrow();
            assertEquals("full", loaded.label);
            assertEquals(Integer.valueOf(3), loaded.qty);
            assertEquals(Boolean.FALSE, loaded.active);
            assertTrue(loaded.flag);
            assertEquals(0, Double.compare(1.25d, loaded.score.doubleValue()));
            assertEquals(0, full.amount.compareTo(loaded.amount));
            assertEquals(LocalDate.of(2024, 5, 6), loaded.day);
            assertEquals(LocalDateTime.of(2024, 5, 6, 7, 8, 9), loaded.stamp);
            assertEquals(Instant.parse("2024-05-06T07:08:09.123Z"), loaded.seen);
            assertEquals(full.token, loaded.token);
            assertEquals(Color.BLUE, loaded.color);
            assertEquals(4, loaded.rank);
            assertNull(loaded.scratch);

            Sample sparse = samples.findById(empty.id).orElseThrow();
            assertNull(sparse.active);
            assertFalse(sparse.flag);
            assertNull(sparse.score);
            assertNull(sparse.amount);
            assertNull(sparse.day);
            assertNull(sparse.stamp);
            assertNull(sparse.seen);
            assertNull(sparse.token);
            assertNull(sparse.color);
            assertEquals(0, sparse.rank);
        }
    }

    @Test
    void nullPrimitiveFromTheDatabaseIsRejected() throws Exception {
        try (MiniSession session = TestSessions.open()) {
            GenericRepository<Counter, Long> counters = session.repository(Counter.class, Long.class);
            counters.createTableIfNotExists();
            try (Connection connection = session.pool().borrow();
                    Statement statement = connection.createStatement()) {
                statement.execute("INSERT INTO \"counters\" (\"legacy\") VALUES (NULL)");
            }
            OrmException failure = assertThrows(OrmException.class, counters::findAll);
            assertTrue(failure.getMessage().contains("primitive"), failure.getMessage());
        }
    }

    @Test
    void closedSessionRejectsTheNextCall() {
        MiniSession session = TestSessions.open();
        GenericRepository<Note, Long> notes = session.repository(Note.class, Long.class);
        notes.createTableIfNotExists();
        session.close();
        OrmException closed = assertThrows(OrmException.class, () -> notes.insert(Note.note("x", "x")));
        assertTrue(closed.getCause() instanceof SQLException);
        assertEquals("pool is closed", closed.getCause().getMessage());
        session.close();
    }

    @Test
    @Timeout(30)
    void concurrentInsertsKeepDistinctIds() throws Exception {
        int threads = 8;
        int perThread = 10;
        try (MiniSession session = TestSessions.open(1, 4, Duration.ofSeconds(5))) {
            GenericRepository<Note, Long> notes = session.repository(Note.class, Long.class);
            notes.createTableIfNotExists();
            ExecutorService executor = Executors.newFixedThreadPool(threads);
            try {
                CyclicBarrier barrier = new CyclicBarrier(threads);
                List<Future<?>> futures = new ArrayList<>();
                for (int thread = 0; thread < threads; thread++) {
                    int id = thread;
                    futures.add(executor.submit(() -> {
                        barrier.await(5, TimeUnit.SECONDS);
                        for (int i = 0; i < perThread; i++) {
                            notes.insert(Note.note("t" + id + "-" + i, "sku-" + id + "-" + i));
                        }
                        return null;
                    }));
                }
                for (Future<?> future : futures) {
                    future.get(20, TimeUnit.SECONDS);
                }
            } finally {
                executor.shutdownNow();
                assertTrue(executor.awaitTermination(2, TimeUnit.SECONDS));
            }
            List<Note> all = notes.findAll();
            assertEquals(threads * perThread, all.size());
            Set<Long> ids = new HashSet<>();
            for (Note note : all) {
                assertTrue(ids.add(note.id));
            }
            assertEquals(threads * perThread, notes.count());
        }
    }

    private static List<String> bodies(List<Note> notes) {
        List<String> bodies = new ArrayList<>();
        for (Note note : notes) {
            bodies.add(note.body);
        }
        return bodies;
    }

    private static List<String> skus(List<Note> notes) {
        List<String> skus = new ArrayList<>();
        for (Note note : notes) {
            skus.add(note.sku);
        }
        return skus;
    }

    @Table(name = "widgets")
    static final class Widget {
        @Id
        @Column(name = "id", nullable = false)
        Integer id;

        @Column(name = "name", nullable = false)
        String name;
    }

    @Table(name = "tags")
    static final class Tag {
        @Id(autoIncrement = false)
        @Column(name = "code", nullable = false)
        String code;

        @Column(name = "label", nullable = false)
        String label;
    }

    @Table(name = "counters")
    static final class Counter {
        @Id
        @Column(name = "id", nullable = false)
        Long id;

        @Column(name = "legacy", nullable = true)
        int legacy;
    }

    enum Color {
        RED,
        BLUE
    }

    @Table(name = "samples")
    static final class Sample {
        @Id
        @Column(name = "id", nullable = false)
        Long id;

        @Column(name = "label", nullable = false)
        String label;

        @Column(name = "qty", nullable = false)
        Integer qty;

        @Column(name = "active", nullable = true)
        Boolean active;

        @Column(name = "flag", nullable = false)
        boolean flag;

        @Column(name = "score", nullable = true)
        Double score;

        @Column(name = "amount", nullable = true)
        BigDecimal amount;

        @Column(name = "day", nullable = true)
        LocalDate day;

        @Column(name = "stamp", nullable = true)
        LocalDateTime stamp;

        @Column(name = "seen", nullable = true)
        Instant seen;

        @Column(name = "token", nullable = true, unique = true)
        UUID token;

        @Column(name = "color", nullable = true)
        Color color;

        @Column(name = "rank", nullable = false)
        int rank;

        String scratch;
    }
}
