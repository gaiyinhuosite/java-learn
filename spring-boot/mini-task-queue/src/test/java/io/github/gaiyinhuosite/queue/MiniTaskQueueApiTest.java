package io.github.gaiyinhuosite.queue;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.gaiyinhuosite.queue.engine.TaskQueueEngine;
import io.github.gaiyinhuosite.queue.handler.GateHandler;
import io.github.gaiyinhuosite.queue.web.TaskController;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Timeout(30)
class MiniTaskQueueApiTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper json;

    @Autowired
    TaskQueueEngine engine;

    @Autowired
    GateHandler gate;

    @BeforeEach
    void reset() throws Exception {
        gate.release();
        assertTrue(gate.awaitIdle(2_000));
        engine.clear();
        gate.prepare();
    }

    @Test
    void submitsAndRunsAnEchoTask() throws Exception {
        MvcResult created = submit(task("echo", objectMap("message", "hello"), 2, 0, null));
        assertEquals(201, created.getResponse().getStatus(), text(created));
        assertTrue(created.getResponse().getContentType().startsWith(MediaType.APPLICATION_JSON_VALUE), text(created));
        JsonNode body = read(created);
        String id = body.get("id").asText();
        String location = created.getResponse().getHeader(HttpHeaders.LOCATION);
        assertNotNull(location);
        assertTrue(location.endsWith("/api/tasks/" + id), location);
        assertEquals("echo", body.get("type").asText());
        assertEquals("hello", body.get("payload").get("message").asText());
        Instant.parse(body.get("createdAt").asText());

        JsonNode done = awaitStatus(id, "SUCCEEDED");
        assertEquals(1, done.get("attemptCount").asInt());
        assertEquals("hello", done.get("result").get("echo").get("message").asText());
        assertEquals(1, done.get("result").get("attempt").asInt());
        assertFalse(done.get("startedAt").isNull());
        assertFalse(done.get("finishedAt").isNull());
        assertTrue(done.get("lastError").isNull());
        assertEquals(1, done.get("attempts").size());

        mvc.perform(get("/api/tasks/" + id))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.id").value(id));
    }

    @Test
    void idempotencyKeyDeduplicatesAndConflicts() throws Exception {
        Map<String, Object> payload = objectMap("message", "same", "n", 1);
        MvcResult created = submit(task("echo", payload, 1, 0, "order-42"));
        assertEquals(201, created.getResponse().getStatus(), text(created));
        assertNull(created.getResponse().getHeader(TaskController.IDEMPOTENT_REPLAY));
        String id = read(created).get("id").asText();

        MvcResult replay = submit(task("echo", objectMap("n", 1, "message", "same"), 1, 0, "order-42"));
        assertEquals(200, replay.getResponse().getStatus(), text(replay));
        assertEquals("true", replay.getResponse().getHeader(TaskController.IDEMPOTENT_REPLAY));
        assertEquals(id, read(replay).get("id").asText());

        MvcResult conflict = submit(task("echo", objectMap("message", "different"), 1, 0, "order-42"));
        assertProblem(conflict, 409, "CONFLICT");
        assertTrue(read(conflict).get("detail").asText().contains("idempotency"));

        JsonNode listed = read(mvc.perform(get("/api/tasks").param("type", "echo")).andReturn());
        assertEquals(1, listed.size());
        awaitStatus(id, "SUCCEEDED");
    }

    @Test
    void concurrentIdempotentSubmitsCreateOneTask() throws Exception {
        String body = json.writeValueAsString(task("echo", objectMap("message", "shared"), 1, 0, "shared-key"));
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<MvcResult>> futures = new ArrayList<>();
            for (int index = 0; index < 8; index++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return submit(body);
                }));
            }
            start.countDown();
            Set<String> ids = ConcurrentHashMap.newKeySet();
            int created = 0;
            int replayed = 0;
            for (Future<MvcResult> future : futures) {
                MvcResult result = future.get(5, TimeUnit.SECONDS);
                int statusCode = result.getResponse().getStatus();
                assertTrue(statusCode == 200 || statusCode == 201, text(result));
                ids.add(read(result).get("id").asText());
                if (statusCode == 201) {
                    created++;
                    assertNull(result.getResponse().getHeader(TaskController.IDEMPOTENT_REPLAY));
                } else {
                    replayed++;
                    assertEquals("true", result.getResponse().getHeader(TaskController.IDEMPOTENT_REPLAY));
                }
            }
            assertEquals(1, ids.size());
            assertEquals(1, created);
            assertEquals(7, replayed);
            awaitStatus(ids.iterator().next(), "SUCCEEDED");
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void retriesUntilAttemptNThenSucceeds() throws Exception {
        String id = createdId(task("fail-n-times", objectMap("failTimes", 2), 3, 0, null));
        JsonNode done = awaitStatus(id, "SUCCEEDED");
        assertEquals(3, done.get("attemptCount").asInt());
        assertEquals(3, done.get("result").get("succeededOnExecution").asInt());
        assertEquals("simulated failure 1 of 2", done.get("attempts").get(0).get("error").asText());
        assertEquals(10, done.get("attempts").get(0).get("nextDelayMs").asLong());
        assertEquals("simulated failure 2 of 2", done.get("attempts").get(1).get("error").asText());
        assertEquals(20, done.get("attempts").get(1).get("nextDelayMs").asLong());
        assertTrue(done.get("attempts").get(2).get("error").isNull());
        assertTrue(done.get("attempts").get(2).get("nextDelayMs").isNull());
        assertTrue(done.get("lastError").isNull());
    }

    @Test
    void deadLetterQueueAndRequeue() throws Exception {
        String id = createdId(task("fail-n-times", objectMap("failTimes", 3), 3, 0, "dead-1"));
        JsonNode dead = awaitStatus(id, "DEAD_LETTER");
        assertEquals(3, dead.get("attemptCount").asInt());
        assertEquals("simulated failure 3 of 3", dead.get("lastError").asText());
        assertTrue(dead.get("result").isNull());
        assertFalse(dead.get("finishedAt").isNull());

        JsonNode dlq = read(mvc.perform(get("/api/tasks/dlq")).andExpect(status().isOk()).andReturn());
        assertEquals(1, dlq.size());
        assertEquals(id, dlq.get(0).get("id").asText());
        assertEquals("DEAD_LETTER", dlq.get(0).get("status").asText());

        MvcResult again = mvc.perform(post("/api/tasks/" + id + "/cancel")).andReturn();
        assertProblem(again, 409, "CONFLICT");

        MvcResult requeued = mvc.perform(post("/api/tasks/" + id + "/requeue")).andReturn();
        assertEquals(200, requeued.getResponse().getStatus(), text(requeued));
        String statusAfter = read(requeued).get("status").asText();
        assertTrue(statusAfter.equals("PENDING") || statusAfter.equals("RUNNING") || statusAfter.equals("SUCCEEDED"),
                text(requeued));

        JsonNode done = awaitStatus(id, "SUCCEEDED");
        assertEquals(4, done.get("result").get("succeededOnExecution").asInt());
        assertEquals(1, done.get("attemptCount").asInt());

        JsonNode emptyDlq = read(mvc.perform(get("/api/tasks/dlq")).andReturn());
        assertEquals(0, emptyDlq.size());

        MvcResult second = mvc.perform(post("/api/tasks/" + id + "/requeue")).andReturn();
        assertProblem(second, 409, "CONFLICT");
    }

    @Test
    void cancelsAPendingTask() throws Exception {
        String id = createdId(task("echo", objectMap("message", "later"), 1, 30_000L, null));
        JsonNode pending = read(mvc.perform(get("/api/tasks/" + id)).andExpect(status().isOk()).andReturn());
        assertEquals("PENDING", pending.get("status").asText());
        assertEquals(30_000L, pending.get("delayMs").asLong());
        assertFalse(pending.get("nextAttemptAt").isNull());

        MvcResult cancelled = mvc.perform(post("/api/tasks/" + id + "/cancel")).andReturn();
        assertEquals(200, cancelled.getResponse().getStatus(), text(cancelled));
        assertEquals("CANCELLED", read(cancelled).get("status").asText());
        Thread.sleep(20);
        assertEquals("CANCELLED", awaitStatus(id, "CANCELLED").get("status").asText());
        assertEquals(0, awaitStatus(id, "CANCELLED").get("attemptCount").asInt());

        assertProblem(mvc.perform(post("/api/tasks/" + id + "/cancel")).andReturn(), 409, "CONFLICT");
        assertProblem(mvc.perform(post("/api/tasks/" + id + "/requeue")).andReturn(), 409, "CONFLICT");
    }

    @Test
    void runningTaskCannotBeCancelled() throws Exception {
        gate.arm(1);
        try {
            String id = createdId(task("gate", objectMap("n", 1), 2, 0, null));
            assertTrue(gate.awaitEntered(2, TimeUnit.SECONDS));
            JsonNode running = read(mvc.perform(get("/api/tasks/" + id)).andReturn());
            assertEquals("RUNNING", running.get("status").asText());
            assertEquals(1, running.get("attemptCount").asInt());
            assertProblem(mvc.perform(post("/api/tasks/" + id + "/cancel")).andReturn(), 409, "CONFLICT");
            gate.release();
            assertEquals("SUCCEEDED", awaitStatus(id, "SUCCEEDED").get("status").asText());
        } finally {
            gate.release();
        }
    }

    @Test
    void workersProcessTasksConcurrently() throws Exception {
        gate.arm(4);
        try {
            List<String> ids = new ArrayList<>();
            for (int index = 0; index < 4; index++) {
                ids.add(createdId(task("gate", objectMap("n", index), 1, 0, null)));
            }
            assertTrue(gate.awaitEntered(2, TimeUnit.SECONDS));
            assertEquals(4, gate.maxInFlight());
            gate.release();
            for (String id : ids) {
                assertEquals("SUCCEEDED", awaitStatus(id, "SUCCEEDED").get("status").asText());
            }
        } finally {
            gate.release();
        }
    }

    @Test
    void filtersTasksAndReportsStats() throws Exception {
        String pending = createdId(task("echo", objectMap("message", "wait"), 1, 30_000L, null));
        String done = createdId(task("webhook-sim", objectMap("url", "https://example.com/hook"), 1, 0, null));
        awaitStatus(done, "SUCCEEDED");

        JsonNode echoes = read(mvc.perform(get("/api/tasks")
                        .param("status", "PENDING")
                        .param("type", "echo"))
                .andExpect(status().isOk())
                .andReturn());
        assertEquals(1, echoes.size());
        assertEquals(pending, echoes.get(0).get("id").asText());

        JsonNode hooks = read(mvc.perform(get("/api/tasks")
                        .param("status", "SUCCEEDED")
                        .param("type", "webhook-sim"))
                .andReturn());
        assertEquals(1, hooks.size());
        assertEquals(done, hooks.get(0).get("id").asText());
        assertEquals(202, hooks.get(0).get("result").get("status").asInt());
        assertEquals(true, hooks.get(0).get("result").get("simulated").asBoolean());

        JsonNode none = read(mvc.perform(get("/api/tasks").param("status", "SUCCEEDED").param("type", "echo"))
                .andReturn());
        assertEquals(0, none.size());

        mvc.perform(get("/api/tasks/stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.byStatus.PENDING").value(1))
                .andExpect(jsonPath("$.byStatus.SUCCEEDED").value(1))
                .andExpect(jsonPath("$.byStatus.FAILED").value(0))
                .andExpect(jsonPath("$.byStatus.RUNNING").value(0))
                .andExpect(jsonPath("$.byStatus.DEAD_LETTER").value(0))
                .andExpect(jsonPath("$.byStatus.CANCELLED").value(0));
    }

    @Test
    void validationNotFoundAndConflictResponses() throws Exception {
        assertProblem(submit("{"), 400, "VALIDATION");
        assertProblem(submit("{\"type\":\"echo\",\"payload\":[],\"maxAttempts\":1}"), 400, "VALIDATION");

        MvcResult fields = submit("{\"payload\":{},\"maxAttempts\":0,\"delayMs\":-1}");
        assertProblem(fields, 400, "VALIDATION");
        JsonNode error = read(fields);
        assertEquals(400, error.get("status").asInt());
        assertEquals("Bad Request", error.get("title").asText());
        assertEquals("urn:queue:validation", error.get("type").asText());
        assertEquals("/api/tasks", error.get("instance").asText());
        assertEquals("type is required", error.get("fields").get("type").asText());
        assertEquals("maxAttempts must be at least 1", error.get("fields").get("maxAttempts").asText());
        assertEquals("delayMs must be at least 0", error.get("fields").get("delayMs").asText());

        assertProblem(submit(task("no-such-handler", objectMap("a", 1), 1, 0, null)), 400, "VALIDATION");
        assertProblem(submit(task("fail-n-times", objectMap(), 1, 0, null)), 400, "VALIDATION");
        assertProblem(submit(task("webhook-sim", objectMap("url", "ftp://example.com/a"), 1, 0, null)), 400, "VALIDATION");
        assertProblem(submit(task("Echo", objectMap("message", "x"), 1, 0, null)), 400, "VALIDATION");

        MvcResult badStatus = mvc.perform(get("/api/tasks").param("status", "NOPE")).andReturn();
        assertProblem(badStatus, 400, "VALIDATION");
        assertEquals("invalid value", read(badStatus).get("fields").get("status").asText());

        assertProblem(mvc.perform(get("/api/tasks/missing-task")).andReturn(), 404, "NOT_FOUND");
        assertProblem(mvc.perform(post("/api/tasks/missing-task/cancel")).andReturn(), 404, "NOT_FOUND");
        assertProblem(mvc.perform(post("/api/tasks/missing-task/requeue")).andReturn(), 404, "NOT_FOUND");
        JsonNode missing = read(mvc.perform(get("/api/tasks/missing-task")).andReturn());
        assertEquals(404, missing.get("status").asInt());
        assertEquals("Not Found", missing.get("title").asText());
        assertEquals("urn:queue:not_found", missing.get("type").asText());
        assertTrue(missing.get("detail").asText().contains("missing-task"));

        String done = createdId(task("echo", objectMap("message", "ok"), 1, 0, null));
        awaitStatus(done, "SUCCEEDED");
        assertProblem(mvc.perform(post("/api/tasks/" + done + "/cancel")).andReturn(), 409, "CONFLICT");
        assertProblem(mvc.perform(post("/api/tasks/" + done + "/requeue")).andReturn(), 409, "CONFLICT");
        JsonNode conflict = read(mvc.perform(post("/api/tasks/" + done + "/requeue")).andReturn());
        assertEquals(409, conflict.get("status").asInt());
        assertEquals("Conflict", conflict.get("title").asText());
        assertEquals("urn:queue:conflict", conflict.get("type").asText());
    }

    private String createdId(Map<String, Object> body) throws Exception {
        MvcResult created = submit(body);
        assertEquals(201, created.getResponse().getStatus(), text(created));
        return read(created).get("id").asText();
    }

    private MvcResult submit(Map<String, Object> body) throws Exception {
        return submit(json.writeValueAsString(body));
    }

    private MvcResult submit(String body) throws Exception {
        return mvc.perform(post("/api/tasks")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andReturn();
    }

    private void assertProblem(MvcResult result, int status, String code) throws Exception {
        assertEquals(status, result.getResponse().getStatus(), text(result));
        assertNotNull(result.getResponse().getContentType(), text(result));
        assertTrue(result.getResponse().getContentType().startsWith("application/problem+json"), text(result));
        JsonNode body = read(result);
        assertEquals(code, body.get("code").asText(), text(result));
        assertEquals(status, body.get("status").asInt(), text(result));
    }

    private JsonNode awaitStatus(String id, String expected) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        JsonNode last = null;
        while (System.nanoTime() < deadline) {
            last = read(mvc.perform(get("/api/tasks/" + id)).andReturn());
            String status = last.get("status").asText();
            if (expected.equals(status)) {
                return last;
            }
            if (("SUCCEEDED".equals(status) || "DEAD_LETTER".equals(status) || "CANCELLED".equals(status))
                    && !expected.equals(status)) {
                break;
            }
            Thread.sleep(5);
        }
        throw new AssertionError("expected " + expected + " but last was " + last);
    }

    private JsonNode read(MvcResult result) throws Exception {
        return json.readTree(text(result));
    }

    private static String text(MvcResult result) throws Exception {
        return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private static Map<String, Object> task(
            String type, Map<String, Object> payload, int maxAttempts, long delayMs, String idempotencyKey) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", type);
        body.put("payload", payload);
        body.put("maxAttempts", maxAttempts);
        body.put("delayMs", delayMs);
        if (idempotencyKey != null) {
            body.put("idempotencyKey", idempotencyKey);
        }
        return body;
    }

    private static Map<String, Object> objectMap(Object... keysAndValues) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int index = 0; index < keysAndValues.length; index += 2) {
            map.put((String) keysAndValues[index], keysAndValues[index + 1]);
        }
        return map;
    }
}
