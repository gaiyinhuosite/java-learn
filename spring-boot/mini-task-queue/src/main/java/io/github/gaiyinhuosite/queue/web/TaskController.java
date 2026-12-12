package io.github.gaiyinhuosite.queue.web;

import io.github.gaiyinhuosite.queue.domain.NewTask;
import io.github.gaiyinhuosite.queue.domain.QueueStats;
import io.github.gaiyinhuosite.queue.domain.SubmitResult;
import io.github.gaiyinhuosite.queue.domain.TaskSnapshot;
import io.github.gaiyinhuosite.queue.domain.TaskStatus;
import io.github.gaiyinhuosite.queue.engine.TaskQueueEngine;
import io.github.gaiyinhuosite.queue.web.dto.SubmitTaskRequest;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/tasks")
public class TaskController {

    public static final String IDEMPOTENT_REPLAY = "X-Idempotent-Replay";

    private final TaskQueueEngine tasks;

    public TaskController(TaskQueueEngine tasks) {
        this.tasks = tasks;
    }

    @PostMapping
    public ResponseEntity<TaskSnapshot> submit(@Valid @RequestBody SubmitTaskRequest request) {
        long delay = request.delayMs() == null ? 0L : request.delayMs();
        SubmitResult result = tasks.submit(new NewTask(
                request.type(),
                request.payload(),
                request.maxAttempts(),
                delay,
                request.idempotencyKey()));
        if (!result.created()) {
            return ResponseEntity.ok().header(IDEMPOTENT_REPLAY, "true").body(result.task());
        }
        return ResponseEntity.created(URI.create("/api/tasks/" + result.task().id())).body(result.task());
    }

    @GetMapping
    public List<TaskSnapshot> list(
            @RequestParam(required = false) TaskStatus status,
            @RequestParam(required = false) String type) {
        return tasks.list(status, type);
    }

    @GetMapping("/stats")
    public QueueStats stats() {
        return tasks.stats();
    }

    @GetMapping("/dlq")
    public List<TaskSnapshot> deadLetter() {
        return tasks.list(TaskStatus.DEAD_LETTER, null);
    }

    @GetMapping("/{id}")
    public TaskSnapshot get(@PathVariable String id) {
        return tasks.get(id);
    }

    @PostMapping("/{id}/cancel")
    public TaskSnapshot cancel(@PathVariable String id) {
        return tasks.cancel(id);
    }

    @PostMapping("/{id}/requeue")
    public TaskSnapshot requeue(@PathVariable String id) {
        return tasks.requeue(id);
    }
}
