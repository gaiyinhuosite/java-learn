package io.github.gaiyinhuosite.shorten;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.gaiyinhuosite.shorten.id.SnowflakeIdGenerator;
import io.github.gaiyinhuosite.shorten.ratelimit.SlidingWindowRateLimiter;
import io.github.gaiyinhuosite.shorten.repo.ClickEventRepository;
import io.github.gaiyinhuosite.shorten.repo.ShortLinkRepository;
import io.github.gaiyinhuosite.shorten.time.MutableClock;
import io.github.gaiyinhuosite.shorten.web.dto.CreateLinkRequest;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
    "shortener.rate-limit.max-requests=2",
    "shortener.rate-limit.window=30s"
})
class CreateLinkRateLimitTest {

    private static final String LIMITED = "198.51.100.10";
    private static final String OTHER = "198.51.100.11";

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
        ((MutableClock) clock).set(MutableClock.DEFAULT_START);
        ids.reset();
        rateLimiter.clear();
        clicks.deleteAll();
        links.deleteAll();
    }

    @Test
    void sameIpIsLimitedUntilTheWindowSlides() throws Exception {
        assertEquals(201, create(LIMITED).getResponse().getStatus());
        assertEquals(201, create(LIMITED).getResponse().getStatus());
        MvcResult blocked = create(LIMITED);
        assertEquals(429, blocked.getResponse().getStatus(), text(blocked));
        mvc.perform(post("/api/v1/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("https://example.com/blocked"))
                        .with(from(LIMITED)))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "30"))
                .andExpect(jsonPath("$.code").value("RATE_LIMITED"))
                .andExpect(jsonPath("$.status").value(429))
                .andExpect(jsonPath("$.title").value("Too Many Requests"))
                .andExpect(jsonPath("$.retryAfter").value(30));
        assertEquals(2L, links.count());

        assertEquals(201, create(OTHER).getResponse().getStatus());
        assertEquals(3L, links.count());

        ((MutableClock) clock).advance(Duration.ofSeconds(30));
        assertEquals(201, create(LIMITED).getResponse().getStatus());
        assertEquals(4L, links.count());
    }

    private MvcResult create(String ip) throws Exception {
        return mvc.perform(post("/api/v1/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("https://example.com/" + ip + "/" + links.count()))
                        .with(from(ip)))
                .andReturn();
    }

    private String body(String url) throws Exception {
        return json.writeValueAsString(new CreateLinkRequest(url, null, null, null));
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
