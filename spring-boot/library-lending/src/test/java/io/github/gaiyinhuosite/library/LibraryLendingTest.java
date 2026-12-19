package io.github.gaiyinhuosite.library;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestClockConfig.class)
class LibraryLendingTest {

    private static final AtomicInteger ISBN_SEQ = new AtomicInteger(1000);
    private static final AtomicInteger MEMBER_SEQ = new AtomicInteger(1000);

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper mapper;

    @Autowired
    MutableClock clock;

    @BeforeEach
    void resetClock() {
        clock.setInstant(Instant.parse("2026-03-01T00:00:00Z"));
    }

    @Test
    void createsBookAndMember() throws Exception {
        long bookId = createBook(nextIsbn(), "航海学", "周航", 2);
        mvc.perform(get("/api/books/" + bookId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.availableCopies").value(2))
                .andExpect(jsonPath("$.title").value("航海学"));

        long memberId = createMember(nextMemberNo(), "  林夏  ", 2);
        mvc.perform(get("/api/members/" + memberId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("林夏"))
                .andExpect(jsonPath("$.maxLoans").value(2))
                .andExpect(jsonPath("$.openLoans").value(0));
    }

    @Test
    void borrowDecrementsCopiesAndSetsDueDate() throws Exception {
        long bookId = createBook(nextIsbn(), "潮汐", "吴", 1);
        long memberId = createMember(nextMemberNo(), "甲", null);
        MvcResult borrowed = mvc.perform(post("/api/loans")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(borrowBody(memberId, bookId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.dueOn").value("2026-03-15"))
                .andExpect(jsonPath("$.fineCents").value(0))
                .andReturn();
        long loanId = mapper.readTree(borrowed.getResponse().getContentAsByteArray()).get("id").asLong();

        mvc.perform(get("/api/books/" + bookId)).andExpect(jsonPath("$.availableCopies").value(0));
        mvc.perform(get("/api/members/" + memberId)).andExpect(jsonPath("$.openLoans").value(1));
        mvc.perform(get("/api/members/" + memberId + "/loans"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(loanId));
    }

    @Test
    void returnOnTimeHasZeroFineAndRestoresCopy() throws Exception {
        long bookId = createBook(nextIsbn(), "灯塔", "陈", 1);
        long memberId = createMember(nextMemberNo(), "乙", 3);
        long loanId = borrow(memberId, bookId);
        clock.setInstant(Instant.parse("2026-03-15T00:00:00Z"));
        mvc.perform(post("/api/loans/" + loanId + "/return"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.returnedOn").value("2026-03-15"))
                .andExpect(jsonPath("$.fineCents").value(0));
        mvc.perform(get("/api/books/" + bookId)).andExpect(jsonPath("$.availableCopies").value(1));
    }

    @Test
    void overdueFineIsFiftyCentsPerDay() throws Exception {
        long bookId = createBook(nextIsbn(), "港口", "赵", 1);
        long memberId = createMember(nextMemberNo(), "丙", 3);
        long loanId = borrow(memberId, bookId);
        clock.setInstant(Instant.parse("2026-03-18T00:00:00Z"));
        mvc.perform(post("/api/loans/" + loanId + "/return"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fineCents").value(150));
    }

    @Test
    void rejectsWhenNoCopiesLeft() throws Exception {
        long bookId = createBook(nextIsbn(), "单本", "丁", 1);
        long first = createMember(nextMemberNo(), "甲", 3);
        long second = createMember(nextMemberNo(), "乙", 3);
        borrow(first, bookId);
        mvc.perform(post("/api/loans")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(borrowBody(second, bookId)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("NO_COPIES"));
        mvc.perform(get("/api/books/" + bookId)).andExpect(jsonPath("$.availableCopies").value(0));
    }

    @Test
    void loanLimitBlocksTheNextBook() throws Exception {
        long memberId = createMember(nextMemberNo(), "限借", 1);
        long first = createBook(nextIsbn(), "一", "作者", 1);
        long second = createBook(nextIsbn(), "二", "作者", 1);
        borrow(memberId, first);
        mvc.perform(post("/api/loans")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(borrowBody(memberId, second)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("LOAN_LIMIT"));
    }

    @Test
    void sameMemberCannotBorrowTheSameBookTwice() throws Exception {
        long bookId = createBook(nextIsbn(), "复本", "作者", 2);
        long memberId = createMember(nextMemberNo(), "甲", 3);
        borrow(memberId, bookId);
        mvc.perform(post("/api/loans")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(borrowBody(memberId, bookId)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("ALREADY_BORROWED"));
        mvc.perform(get("/api/books/" + bookId)).andExpect(jsonPath("$.availableCopies").value(1));
    }

    @Test
    void returningTwiceConflicts() throws Exception {
        long bookId = createBook(nextIsbn(), "还书", "作者", 1);
        long memberId = createMember(nextMemberNo(), "甲", 3);
        long loanId = borrow(memberId, bookId);
        mvc.perform(post("/api/loans/" + loanId + "/return")).andExpect(status().isOk());
        mvc.perform(post("/api/loans/" + loanId + "/return"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("ALREADY_RETURNED"));
        mvc.perform(get("/api/books/" + bookId)).andExpect(jsonPath("$.availableCopies").value(1));
    }

    @Test
    void validationAndMissingIds() throws Exception {
        mvc.perform(post("/api/books")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"isbn\":\"12\",\"title\":\"x\",\"author\":\"y\",\"copies\":1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("VALIDATION"))
                .andExpect(jsonPath("$.fields.isbn", containsString("isbn")));
        mvc.perform(get("/api/books/999999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));
        mvc.perform(post("/api/loans")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"memberId\":999999,\"bookId\":999999}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void duplicateIsbnConflicts() throws Exception {
        String isbn = nextIsbn();
        createBook(isbn, "原书", "作者", 1);
        mvc.perform(post("/api/books")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(bookBody(isbn, "另一本", "作者", 1)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("DUPLICATE"));
    }

    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    void lastCopyCannotGoNegativeWhenBorrowedConcurrently() throws Exception {
        long bookId = createBook(nextIsbn(), "抢书", "作者", 1);
        int threads = 8;
        long[] members = new long[threads];
        for (int i = 0; i < threads; i++) {
            members[i] = createMember(nextMemberNo(), "读者" + i, 3);
        }
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        try {
            List<Future<Integer>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                long memberId = members[i];
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    if (!go.await(5, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("start");
                    }
                    MvcResult result = mvc.perform(post("/api/loans")
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(borrowBody(memberId, bookId)))
                            .andReturn();
                    return result.getResponse().getStatus();
                }));
            }
            if (!ready.await(5, TimeUnit.SECONDS)) {
                throw new AssertionError("workers not ready");
            }
            go.countDown();
            int created = 0;
            int conflict = 0;
            for (Future<Integer> future : futures) {
                int status = future.get(15, TimeUnit.SECONDS);
                if (status == 201) {
                    created++;
                } else if (status == 409) {
                    conflict++;
                } else {
                    throw new AssertionError("unexpected status " + status);
                }
            }
            if (created != 1 || conflict != threads - 1) {
                throw new AssertionError("created=" + created + " conflict=" + conflict);
            }
        } finally {
            pool.shutdownNow();
        }
        mvc.perform(get("/api/books/" + bookId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.availableCopies").value(0));
    }

    private long createBook(String isbn, String title, String author, int copies) throws Exception {
        MvcResult result = mvc.perform(post("/api/books")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(bookBody(isbn, title, author, copies)))
                .andExpect(status().isCreated())
                .andReturn();
        return mapper.readTree(result.getResponse().getContentAsByteArray()).get("id").asLong();
    }

    private long createMember(String memberNo, String name, Integer maxLoans) throws Exception {
        String body = maxLoans == null
                ? "{\"memberNo\":\"" + memberNo + "\",\"name\":\"" + name + "\"}"
                : "{\"memberNo\":\"" + memberNo + "\",\"name\":\"" + name + "\",\"maxLoans\":" + maxLoans + "}";
        MvcResult result = mvc.perform(post("/api/members")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn();
        return mapper.readTree(result.getResponse().getContentAsByteArray()).get("id").asLong();
    }

    private long borrow(long memberId, long bookId) throws Exception {
        MvcResult result = mvc.perform(post("/api/loans")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(borrowBody(memberId, bookId)))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode node = mapper.readTree(result.getResponse().getContentAsByteArray());
        return node.get("id").asLong();
    }

    private static String bookBody(String isbn, String title, String author, int copies) {
        return "{\"isbn\":\"" + isbn + "\",\"title\":\"" + title + "\",\"author\":\"" + author + "\",\"copies\":"
                + copies + "}";
    }

    private static String borrowBody(long memberId, long bookId) {
        return "{\"memberId\":" + memberId + ",\"bookId\":" + bookId + "}";
    }

    private static String nextIsbn() {
        return String.format("97800000%05d", ISBN_SEQ.incrementAndGet());
    }

    private static String nextMemberNo() {
        return "M" + MEMBER_SEQ.incrementAndGet();
    }
}
