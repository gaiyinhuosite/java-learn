package io.github.gaiyinhuosite.shorten;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.gaiyinhuosite.shorten.domain.ShortLink;
import io.github.gaiyinhuosite.shorten.id.Base62;
import io.github.gaiyinhuosite.shorten.id.SnowflakeIdGenerator;
import io.github.gaiyinhuosite.shorten.ratelimit.SlidingWindowRateLimiter;
import io.github.gaiyinhuosite.shorten.repo.ClickEventRepository;
import io.github.gaiyinhuosite.shorten.repo.ShortLinkRepository;
import io.github.gaiyinhuosite.shorten.time.MutableClock;
import io.github.gaiyinhuosite.shorten.web.dto.ClickStat;
import io.github.gaiyinhuosite.shorten.web.dto.CreateLinkRequest;
import io.github.gaiyinhuosite.shorten.web.dto.LinkResponse;
import io.github.gaiyinhuosite.shorten.web.dto.LinkStatsResponse;
import io.github.gaiyinhuosite.shorten.web.dto.ReferrerStat;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class UrlShortenerApiTest {

    private static final String IP = "203.0.113.10";
    private static final Pattern CODE = Pattern.compile("[0-9A-Za-z]+");
    private static final Pattern HASH = Pattern.compile("[0-9a-f]{64}");

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper json;

    @Autowired
    Clock clock;

    @Autowired
    SnowflakeIdGenerator ids;

    @Autowired
    SlidingWindowRateLimiter rateLimiter;

    @Autowired
    ShortLinkRepository links;

    @Autowired
    ClickEventRepository clicks;

    @BeforeEach
    void reset() {
        time().set(MutableClock.DEFAULT_START);
        ids.reset();
        rateLimiter.clear();
        clicks.deleteAll();
        links.deleteAll();
    }

    @Test
    void createsAShortLinkAndRedirects() throws Exception {
        String url = "https://example.com/docs?q=snowflake&lang=zh";
        MvcResult created = mvc.perform(post("/api/v1/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(new CreateLinkRequest(url, null, null, null)))
                        .with(from(IP)))
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andReturn();
        LinkResponse body = json.readValue(text(created), LinkResponse.class);
        assertTrue(CODE.matcher(body.code()).matches(), body.code());
        assertEquals(url, body.url());
        assertEquals("http://localhost:8080/r/" + body.code(), body.shortUrl());
        assertEquals(body.shortUrl(), created.getResponse().getHeader(HttpHeaders.LOCATION));
        assertEquals(MutableClock.DEFAULT_START, body.createdAt());
        assertNull(body.expiresAt());

        mvc.perform(get("/r/" + body.code())
                        .header(HttpHeaders.REFERER, "https://news.example/item")
                        .header(HttpHeaders.USER_AGENT, "JUnit")
                        .with(from("203.0.113.20")))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION, url));

        LinkStatsResponse stats = stats(body.code());
        assertEquals(1L, stats.totalClicks());
        assertEquals(1L, stats.uniqueVisitors());
        assertEquals("https://news.example/item", stats.topReferrers().get(0).referrer());
    }

    @Test
    void generatedCodesAreSnowflakeIds() throws Exception {
        LinkResponse first = create("https://example.com/one", null, null, null, IP);
        LinkResponse second = create("https://example.com/two", null, null, null, IP);
        long firstId = Base62.decode(first.code());
        long secondId = Base62.decode(second.code());
        assertTrue(secondId > firstId);
        assertEquals(0L, SnowflakeIdGenerator.sequence(firstId));
        assertEquals(1L, SnowflakeIdGenerator.sequence(secondId));
        assertEquals(1L, SnowflakeIdGenerator.workerId(firstId));
        assertEquals(time().millis(), SnowflakeIdGenerator.timestampMillis(firstId));
        assertEquals(time().millis(), SnowflakeIdGenerator.timestampMillis(secondId));
    }

    @Test
    void acceptsCustomCodeAndTtl() throws Exception {
        LinkResponse custom = create("http://example.com/plain", "Abc", 120L, null, IP);
        assertEquals("Abc", custom.code());
        assertEquals("http://example.com/plain", custom.url());
        assertEquals(MutableClock.DEFAULT_START.plusSeconds(120), custom.expiresAt());

        String wide = "C".repeat(32);
        LinkResponse boundary = create("https://example.com/wide", wide, ShortenerLimits.MAX_TTL_SECONDS, null, IP);
        assertEquals(wide, boundary.code());
        assertEquals(MutableClock.DEFAULT_START.plusSeconds(ShortenerLimits.MAX_TTL_SECONDS), boundary.expiresAt());
    }

    @Test
    void customCodeConflict() throws Exception {
        create("https://example.com/first", "Launch1", null, null, IP);
        MvcResult again = send(new CreateLinkRequest("https://example.com/second", "Launch1", null, null), IP);
        assertEquals(409, again.getResponse().getStatus(), text(again));
        assertTrue(again.getResponse().getContentType().startsWith("application/problem+json"), text(again));
        mvc.perform(post("/api/v1/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(
                                new CreateLinkRequest("https://example.com/third", "Launch1", null, null)))
                        .with(from("203.0.113.11")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CODE_TAKEN"))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.title").value("Conflict"))
                .andExpect(jsonPath("$.type").value("urn:shortener:code_taken"))
                .andExpect(jsonPath("$.detail").value("custom code is already taken"))
                .andExpect(jsonPath("$.instance").value("/api/v1/links"));
        assertEquals(1L, links.count());
    }

    @Test
    void rejectsInvalidRequests() throws Exception {
        MvcResult fields = send(new CreateLinkRequest("ftp://files.example/a", "no", 0L, null), IP);
        assertEquals(400, fields.getResponse().getStatus(), text(fields));
        mvc.perform(post("/api/v1/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(new CreateLinkRequest("ftp://files.example/a", "no", 0L, null)))
                        .with(from(IP)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION"))
                .andExpect(jsonPath("$.fields.url").exists())
                .andExpect(jsonPath("$.fields.customCode").exists())
                .andExpect(jsonPath("$.fields.ttlSeconds").exists());

        assertInvalid(new CreateLinkRequest("   ", null, null, null), "url");
        assertInvalid(new CreateLinkRequest("javascript:alert(1)", null, null, null), "url");
        assertInvalid(new CreateLinkRequest("https://example.com/" + "a".repeat(40), "X".repeat(33), null, null), "customCode");
        assertInvalid(
                new CreateLinkRequest("https://example.com/big", null, ShortenerLimits.MAX_TTL_SECONDS + 1, null),
                "ttlSeconds");

        MvcResult broken = mvc.perform(post("/api/v1/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{")
                        .with(from(IP)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION"))
                .andExpect(jsonPath("$.detail").value("request body is not valid JSON"))
                .andReturn();
        assertTrue(text(broken).contains("request body is not valid JSON"));
    }

    @Test
    void rejectsBusinessRuleViolations() throws Exception {
        MvcResult missingHost = send(new CreateLinkRequest("http:///missing-host", null, null, null), IP);
        assertEquals(400, missingHost.getResponse().getStatus(), text(missingHost));
        assertTrue(text(missingHost).contains("absolute http"), text(missingHost));

        MvcResult both = send(
                new CreateLinkRequest(
                        "https://example.com/both", null, 60L, MutableClock.DEFAULT_START.plusSeconds(120)),
                IP);
        assertEquals(400, both.getResponse().getStatus(), text(both));
        assertTrue(text(both).contains("not both"), text(both));

        MvcResult past = send(
                new CreateLinkRequest("https://example.com/past", null, null, MutableClock.DEFAULT_START.minusSeconds(5)),
                IP);
        assertEquals(400, past.getResponse().getStatus(), text(past));
        assertTrue(text(past).contains("future"), text(past));
        assertEquals(0L, links.count());
    }

    @Test
    void missingLinkIsNotFound() throws Exception {
        mvc.perform(get("/r/missingcode"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.title").value("Not Found"));
        mvc.perform(get("/api/v1/links/missingcode/stats"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
        mvc.perform(delete("/api/v1/links/missingcode"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void expiredLinkIsGoneAndStillHasStats() throws Exception {
        LinkResponse link = create("https://example.com/gone", null, 30L, null, IP);
        mvc.perform(get("/r/" + link.code()).with(from(IP))).andExpect(status().isFound());
        time().advance(Duration.ofSeconds(29));
        mvc.perform(get("/r/" + link.code()).with(from(IP))).andExpect(status().isFound());
        time().advance(Duration.ofSeconds(1));
        mvc.perform(get("/r/" + link.code()).with(from(IP)))
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("GONE"))
                .andExpect(jsonPath("$.title").value("Gone"));
        LinkStatsResponse stats = stats(link.code());
        assertEquals(2L, stats.totalClicks());
        assertEquals(MutableClock.DEFAULT_START.plusSeconds(30), stats.expiresAt());
        assertEquals(link.url(), stats.url());
    }

    @Test
    void deleteDisablesTheLinkAndKeepsTheCode() throws Exception {
        LinkResponse link = create("https://example.com/keep", "keepme", null, null, IP);
        mvc.perform(get("/r/keepme").with(from(IP))).andExpect(status().isFound());
        mvc.perform(delete("/api/v1/links/keepme")).andExpect(status().isNoContent());
        mvc.perform(get("/r/keepme")).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/links/keepme/stats")).andExpect(status().isNotFound());
        mvc.perform(delete("/api/v1/links/keepme")).andExpect(status().isNotFound());
        assertEquals(1L, links.count());
        assertEquals(1L, clicks.count());
        ShortLink stored = links.findByCode("keepme").orElseThrow();
        assertFalse(stored.isActive());
        MvcResult reused = send(new CreateLinkRequest("https://example.com/other", "keepme", null, null), IP);
        assertEquals(409, reused.getResponse().getStatus(), text(reused));
        assertEquals(link.code(), "keepme");
    }

    @Test
    void aggregatesClickStats() throws Exception {
        LinkResponse link = create("https://example.com/stats", null, null, null, IP);
        String longAgent = "U".repeat(600);
        click(link.code(), "203.0.113.10", "https://news.example/a", longAgent);
        time().advance(Duration.ofSeconds(1));
        click(link.code(), "203.0.113.10", "https://news.example/a", "AgentA");
        time().advance(Duration.ofSeconds(1));
        click(link.code(), "203.0.113.11", "https://blog.example/b", "AgentB");
        time().advance(Duration.ofSeconds(1));
        click(link.code(), "203.0.113.11", null, "AgentB");

        LinkStatsResponse stats = stats(link.code());
        assertEquals(link.url(), stats.url());
        assertEquals(MutableClock.DEFAULT_START, stats.createdAt());
        assertNull(stats.expiresAt());
        assertEquals(4L, stats.totalClicks());
        assertEquals(2L, stats.uniqueVisitors());

        Map<String, Long> referrers = new HashMap<>();
        for (ReferrerStat stat : stats.topReferrers()) {
            referrers.put(stat.referrer(), stat.count());
        }
        assertEquals(2L, referrers.get("https://news.example/a"));
        assertEquals(1L, referrers.get("https://blog.example/b"));
        assertEquals(1L, referrers.get(null));

        List<ClickStat> recent = stats.recentClicks();
        assertEquals(4, recent.size());
        assertEquals(MutableClock.DEFAULT_START.plusSeconds(3), recent.get(0).clickedAt());
        assertNull(recent.get(0).referrer());
        assertEquals(MutableClock.DEFAULT_START, recent.get(3).clickedAt());
        assertEquals(512, recent.get(3).userAgent().length());
        assertTrue(recent.get(3).userAgent().startsWith("U"));
        assertNotEquals(longAgent, recent.get(3).userAgent());

        assertTrue(HASH.matcher(recent.get(0).ipHash()).matches(), recent.get(0).ipHash());
        assertEquals(recent.get(1).ipHash(), recent.get(0).ipHash());
        assertEquals(recent.get(3).ipHash(), recent.get(2).ipHash());
        assertNotEquals(recent.get(0).ipHash(), recent.get(3).ipHash());
        assertFalse(recent.get(0).ipHash().contains("203.0.113.11"), recent.get(0).ipHash());
    }

    @Test
    @Timeout(30)
    void concurrentCreatesAllocateUniqueCodes() throws Exception {
        int threads = 16;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        try {
            List<Future<String>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                int index = i;
                String url = "https://example.com/item/" + index;
                String body = json.writeValueAsString(new CreateLinkRequest(url, null, null, null));
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    if (!go.await(5, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("timed out waiting to start");
                    }
                    try {
                        MvcResult result = mvc.perform(post("/api/v1/links")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(body)
                                        .with(from("203.0.113." + (index + 1))))
                                .andReturn();
                        if (result.getResponse().getStatus() != 201) {
                            throw new IllegalStateException(result.getResponse().getStatus() + " " + text(result));
                        }
                        return json.readValue(text(result), LinkResponse.class).code();
                    } catch (RuntimeException ex) {
                        throw ex;
                    } catch (Exception ex) {
                        throw new IllegalStateException(ex);
                    }
                }));
            }
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            go.countDown();
            Set<String> codes = new HashSet<>();
            for (Future<String> future : futures) {
                assertTrue(codes.add(future.get(20, TimeUnit.SECONDS)));
            }
            assertEquals(threads, codes.size());
            for (int i = 0; i < threads; i++) {
                String code = futures.get(i).get();
                mvc.perform(get("/r/" + code))
                        .andExpect(status().isFound())
                        .andExpect(header().string(HttpHeaders.LOCATION, "https://example.com/item/" + i));
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @Timeout(30)
    void concurrentCustomCodeAllowsOneWinner() throws Exception {
        int threads = 8;
        String body = json.writeValueAsString(new CreateLinkRequest("https://example.com/race", "RaceCode", null, null));
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        try {
            List<Future<MvcResult>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                int index = i;
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    if (!go.await(5, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("timed out waiting to start");
                    }
                    try {
                        return mvc.perform(post("/api/v1/links")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(body)
                                        .with(from("192.0.2." + (index + 1))))
                                .andReturn();
                    } catch (Exception ex) {
                        throw new IllegalStateException(ex);
                    }
                }));
            }
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            go.countDown();
            int created = 0;
            int conflict = 0;
            for (Future<MvcResult> future : futures) {
                MvcResult result = future.get(20, TimeUnit.SECONDS);
                int status = result.getResponse().getStatus();
                if (status == 201) {
                    created++;
                    assertEquals("RaceCode", json.readValue(text(result), LinkResponse.class).code());
                } else if (status == 409) {
                    conflict++;
                    assertTrue(text(result).contains("CODE_TAKEN"), text(result));
                } else {
                    throw new AssertionError(status + " " + text(result));
                }
            }
            assertEquals(1, created);
            assertEquals(threads - 1, conflict);
        } finally {
            pool.shutdownNow();
        }
    }

    private void assertInvalid(CreateLinkRequest request, String field) throws Exception {
        mvc.perform(post("/api/v1/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(request))
                        .with(from(IP)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION"))
                .andExpect(jsonPath("$.fields." + field).exists());
    }

    private LinkResponse create(String url, String customCode, Long ttl, Instant expiresAt, String ip) throws Exception {
        MvcResult result = send(new CreateLinkRequest(url, customCode, ttl, expiresAt), ip);
        assertEquals(201, result.getResponse().getStatus(), text(result));
        return json.readValue(text(result), LinkResponse.class);
    }

    private MvcResult send(CreateLinkRequest request, String ip) throws Exception {
        return mvc.perform(post("/api/v1/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(request))
                        .with(from(ip)))
                .andReturn();
    }

    private LinkStatsResponse stats(String code) throws Exception {
        MvcResult result = mvc.perform(get("/api/v1/links/" + code + "/stats"))
                .andExpect(status().isOk())
                .andReturn();
        return json.readValue(text(result), LinkStatsResponse.class);
    }

    private void click(String code, String ip, String referrer, String userAgent) throws Exception {
        MockHttpServletRequestBuilder request = get("/r/" + code).with(from(ip));
        if (referrer != null) {
            request = request.header(HttpHeaders.REFERER, referrer);
        }
        if (userAgent != null) {
            request = request.header(HttpHeaders.USER_AGENT, userAgent);
        }
        mvc.perform(request).andExpect(status().isFound());
    }

    private MutableClock time() {
        return (MutableClock) clock;
    }

    private static String text(MvcResult result) throws Exception {
        return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private static RequestPostProcessor from(String ip) {
        return request -> {
            request.setRemoteAddr(ip);
            return request;
        };
    }
}
