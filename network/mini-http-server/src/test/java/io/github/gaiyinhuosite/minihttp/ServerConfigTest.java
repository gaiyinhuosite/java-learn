package io.github.gaiyinhuosite.minihttp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class ServerConfigTest {

    @Test
    void defaultsBindLoopbackEphemeralPort() {
        ServerConfig config = ServerConfig.builder().build();
        assertEquals("127.0.0.1", config.host());
        assertEquals(0, config.port());
        assertEquals(4, config.workerThreads());
        assertEquals(1024 * 1024, config.maxBodyBytes());
    }

    @Test
    void rejectsImpossibleLimits() {
        assertThrows(IllegalArgumentException.class, () -> ServerConfig.builder().port(-1).build());
        assertThrows(IllegalArgumentException.class, () -> ServerConfig.builder().port(65536).build());
        assertThrows(IllegalArgumentException.class, () -> ServerConfig.builder().host("  ").build());
        assertThrows(IllegalArgumentException.class, () -> ServerConfig.builder().workerThreads(0).build());
        assertThrows(IllegalArgumentException.class, () -> ServerConfig.builder().maxBodyBytes(-1).build());
        assertThrows(IllegalArgumentException.class, () -> ServerConfig.builder().maxHeaderBytes(8).build());
        assertThrows(IllegalArgumentException.class,
                () -> ServerConfig.builder().shutdownGrace(Duration.ZERO).build());
    }
}
