package io.github.gaiyinhuosite.http;

import java.time.Duration;
import java.util.Objects;

/**
 * Limits and timeouts for {@link HttpServer}.
 *
 * <p>The queue is bounded. Header and body limits are byte counts, not character counts. Timeouts
 * passed to the socket are milliseconds; a duration that rounds down to zero is rejected.
 */
public final class HttpServerConfig {

    private final String host;
    private final int port;
    private final int workerThreads;
    private final int queueCapacity;
    private final int maxRequestLineBytes;
    private final int maxHeaderLineBytes;
    private final int maxHeaderBytes;
    private final int maxBodyBytes;
    private final Duration idleTimeout;
    private final Duration requestTimeout;
    private final Duration shutdownGrace;

    private HttpServerConfig(
            String host,
            int port,
            int workerThreads,
            int queueCapacity,
            int maxRequestLineBytes,
            int maxHeaderLineBytes,
            int maxHeaderBytes,
            int maxBodyBytes,
            Duration idleTimeout,
            Duration requestTimeout,
            Duration shutdownGrace) {
        this.host = host;
        this.port = port;
        this.workerThreads = workerThreads;
        this.queueCapacity = queueCapacity;
        this.maxRequestLineBytes = maxRequestLineBytes;
        this.maxHeaderLineBytes = maxHeaderLineBytes;
        this.maxHeaderBytes = maxHeaderBytes;
        this.maxBodyBytes = maxBodyBytes;
        this.idleTimeout = idleTimeout;
        this.requestTimeout = requestTimeout;
        this.shutdownGrace = shutdownGrace;
    }

    public static Builder builder() {
        return new Builder();
    }

    public String host() {
        return host;
    }

    public int port() {
        return port;
    }

    public int workerThreads() {
        return workerThreads;
    }

    public int queueCapacity() {
        return queueCapacity;
    }

    public int maxRequestLineBytes() {
        return maxRequestLineBytes;
    }

    public int maxHeaderLineBytes() {
        return maxHeaderLineBytes;
    }

    public int maxHeaderBytes() {
        return maxHeaderBytes;
    }

    public int maxBodyBytes() {
        return maxBodyBytes;
    }

    public Duration idleTimeout() {
        return idleTimeout;
    }

    public Duration requestTimeout() {
        return requestTimeout;
    }

    public Duration shutdownGrace() {
        return shutdownGrace;
    }

    int idleTimeoutMillis() {
        return (int) idleTimeout.toMillis();
    }

    int requestTimeoutMillis() {
        return (int) requestTimeout.toMillis();
    }

    int shutdownGraceMillis() {
        return (int) shutdownGrace.toMillis();
    }

    /** Defaults: loopback, ephemeral port, 4 workers, queue of 64, 8 KiB lines, 1 MiB body. */
    public static final class Builder {

        private String host = "127.0.0.1";
        private int port;
        private int workerThreads = 4;
        private int queueCapacity = 64;
        private int maxRequestLineBytes = 8192;
        private int maxHeaderLineBytes = 8192;
        private int maxHeaderBytes = 32 * 1024;
        private int maxBodyBytes = 1024 * 1024;
        private Duration idleTimeout = Duration.ofSeconds(30);
        private Duration requestTimeout = Duration.ofSeconds(10);
        private Duration shutdownGrace = Duration.ofSeconds(5);

        public Builder host(String host) {
            this.host = Objects.requireNonNull(host, "host");
            return this;
        }

        public Builder port(int port) {
            this.port = port;
            return this;
        }

        public Builder workerThreads(int workerThreads) {
            this.workerThreads = workerThreads;
            return this;
        }

        public Builder queueCapacity(int queueCapacity) {
            this.queueCapacity = queueCapacity;
            return this;
        }

        public Builder maxRequestLineBytes(int maxRequestLineBytes) {
            this.maxRequestLineBytes = maxRequestLineBytes;
            return this;
        }

        public Builder maxHeaderLineBytes(int maxHeaderLineBytes) {
            this.maxHeaderLineBytes = maxHeaderLineBytes;
            return this;
        }

        public Builder maxHeaderBytes(int maxHeaderBytes) {
            this.maxHeaderBytes = maxHeaderBytes;
            return this;
        }

        public Builder maxBodyBytes(int maxBodyBytes) {
            this.maxBodyBytes = maxBodyBytes;
            return this;
        }

        public Builder idleTimeout(Duration idleTimeout) {
            this.idleTimeout = Objects.requireNonNull(idleTimeout, "idleTimeout");
            return this;
        }

        public Builder requestTimeout(Duration requestTimeout) {
            this.requestTimeout = Objects.requireNonNull(requestTimeout, "requestTimeout");
            return this;
        }

        public Builder shutdownGrace(Duration shutdownGrace) {
            this.shutdownGrace = Objects.requireNonNull(shutdownGrace, "shutdownGrace");
            return this;
        }

        public HttpServerConfig build() {
            if (host.isBlank()) {
                throw new IllegalArgumentException("host");
            }
            if (port < 0 || port > 65535) {
                throw new IllegalArgumentException("port");
            }
            if (workerThreads < 1) {
                throw new IllegalArgumentException("workerThreads");
            }
            if (queueCapacity < 1) {
                throw new IllegalArgumentException("queueCapacity");
            }
            if (maxRequestLineBytes < 1) {
                throw new IllegalArgumentException("maxRequestLineBytes");
            }
            if (maxHeaderLineBytes < 1) {
                throw new IllegalArgumentException("maxHeaderLineBytes");
            }
            if (maxHeaderBytes < 1) {
                throw new IllegalArgumentException("maxHeaderBytes");
            }
            if (maxBodyBytes < 0) {
                throw new IllegalArgumentException("maxBodyBytes");
            }
            requireMillis(idleTimeout, "idleTimeout");
            requireMillis(requestTimeout, "requestTimeout");
            requireMillis(shutdownGrace, "shutdownGrace");
            return new HttpServerConfig(
                    host,
                    port,
                    workerThreads,
                    queueCapacity,
                    maxRequestLineBytes,
                    maxHeaderLineBytes,
                    maxHeaderBytes,
                    maxBodyBytes,
                    idleTimeout,
                    requestTimeout,
                    shutdownGrace);
        }

        private static void requireMillis(Duration duration, String name) {
            long millis = duration.toMillis();
            if (millis <= 0L || millis > Integer.MAX_VALUE) {
                throw new IllegalArgumentException(name);
            }
        }
    }
}
