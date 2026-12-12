package io.github.gaiyinhuosite.queue;

import io.github.gaiyinhuosite.queue.config.QueueProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties(QueueProperties.class)
public class MiniTaskQueueApplication {

    public static void main(String[] args) {
        SpringApplication.run(MiniTaskQueueApplication.class, args);
    }
}
