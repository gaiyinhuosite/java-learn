package io.github.gaiyinhuosite.queue.config;

import io.github.gaiyinhuosite.queue.engine.QueueSettings;
import io.github.gaiyinhuosite.queue.engine.TaskQueueEngine;
import io.github.gaiyinhuosite.queue.handler.TaskHandler;
import io.github.gaiyinhuosite.queue.handler.TaskHandlerRegistry;
import java.time.Clock;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class QueueConfig {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    TaskHandlerRegistry taskHandlerRegistry(List<TaskHandler> handlers) {
        return new TaskHandlerRegistry(handlers);
    }

    @Bean(destroyMethod = "close")
    TaskQueueEngine taskQueueEngine(TaskHandlerRegistry registry, QueueProperties properties, Clock clock) {
        TaskQueueEngine engine = new TaskQueueEngine(
                registry,
                new QueueSettings(properties.getWorkers(), properties.getBaseDelayMs(), properties.getMaxDelayMs()),
                clock);
        engine.start();
        return engine;
    }
}
