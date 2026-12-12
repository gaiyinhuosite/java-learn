package io.github.gaiyinhuosite.queue.config;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "queue")
public class QueueProperties {

    @Min(1)
    @Max(64)
    private int workers = 4;

    @Min(0)
    @Max(86_400_000)
    private long baseDelayMs = 200;

    @Min(0)
    @Max(86_400_000)
    private long maxDelayMs = 30_000;

    @AssertTrue(message = "queue.max-delay-ms must be greater than or equal to queue.base-delay-ms")
    public boolean isDelayRangeValid() {
        return maxDelayMs >= baseDelayMs;
    }

    public int getWorkers() {
        return workers;
    }

    public void setWorkers(int workers) {
        this.workers = workers;
    }

    public long getBaseDelayMs() {
        return baseDelayMs;
    }

    public void setBaseDelayMs(long baseDelayMs) {
        this.baseDelayMs = baseDelayMs;
    }

    public long getMaxDelayMs() {
        return maxDelayMs;
    }

    public void setMaxDelayMs(long maxDelayMs) {
        this.maxDelayMs = maxDelayMs;
    }
}
