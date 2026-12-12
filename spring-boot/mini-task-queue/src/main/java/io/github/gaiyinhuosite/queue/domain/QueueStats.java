package io.github.gaiyinhuosite.queue.domain;

import java.util.Map;

public record QueueStats(int total, Map<String, Integer> byStatus) {
}
