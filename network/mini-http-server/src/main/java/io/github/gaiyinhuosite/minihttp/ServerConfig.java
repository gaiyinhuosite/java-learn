package io.github.gaiyinhuosite.minihttp;

import java.time.Duration;
import java.util.Objects;

/**
 * Bind address, worker-pool size, and the byte limits enforced while a request is still being read.
 */
public final class ServerConfig {

    private final String host;
    private final int port;
    private final int workerThreads;
    private final int queueCapacity;
    private final int backlog;
    private final int maxRequestLineBytes;
    private final int maxHeaderBytes;
    private final int maxBodyBytes;
    private final Duration shutdownGrace;

    private ServerConfig(
            String host,
            int port,
            int workerThreads,
            int queueCapacity,
            int backlog,
            int maxRequestLineBytes,
            int maxHeaderBytes,
            int maxBodyBytes,
            Duration shutdownGrace) {
        this.host = host;
        this.port = port;
        this.workerThreads = workerThreads;
        this.queueCapacity = queueCapacity;
        this.backlog = backlog;
        this.maxRequestLineBytes = maxRequestLineBytes;
        this.maxHeaderBytes = maxHeaderBytes;
        this.maxBodyBytes = maxBodyBytes;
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

    public int backlog() {
        return backlog;
    }

    public int maxRequestLineBytes() {
        return maxRequestLineBytes;
    }

    public int maxHeaderBytes() {
        return maxHeaderBytes;
    }

    public int maxBodyBytes() {
        return maxBodyBytes;
    }

    public Duration shutdownGrace() {
        return shutdownGrace;
    }

    /** Defaults: loopback, ephemeral port, 4 workers, 8 KiB request line, 32 KiB headers, 1 MiB body. */
    public static final class Builder {

        private String host = "127.0.0.1";
        private int port;
        private int workerThreads = 4;
        private int queueCapacity = 256;
        private int backlog = 128;
        private int maxRequestLineBytes = 8192;
        private int maxHeaderBytes = 32 * 1024;
        private int maxBodyBytes = 1024 * 1024;
        private Duration shutdownGrace = Duration.ofSeconds(2);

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

        public Builder backlog(int backlog) {
            this.backlog = backlog;
            return this;
        }

        public Builder maxRequestLineBytes(int maxRequestLineBytes) {
            this.maxRequestLineBytes = maxRequestLineBytes;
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

        public Builder shutdownGrace(Duration shutdownGrace) {
            this.shutdownGrace = Objects.requireNonNull(shutdownGrace, "shutdownGrace");
            return this;
        }

        public ServerConfig build() {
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
            if (backlog < 1) {
                throw new IllegalArgumentException("backlog");
            }
            if (maxRequestLineBytes < 16) {
                throw new IllegalArgumentException("maxRequestLineBytes");
            }
            if (maxHeaderBytes < maxRequestLineBytes) {
                throw new IllegalArgumentException("maxHeaderBytes");
            }
            if (maxBodyBytes < 0) {
                throw new IllegalArgumentException("maxBodyBytes");
            }
            long graceMillis = shutdownGrace.toMillis();
            if (graceMillis <= 0L || graceMillis > Integer.MAX_VALUE) {
                throw new IllegalArgumentException("shutdownGrace");
            }
            return new ServerConfig(
                    host,
                    port,
                    workerThreads,
                    queueCapacity,
                    backlog,
                    maxRequestLineBytes,
                    maxHeaderBytes,
                    maxBodyBytes,
                    shutdownGrace);
        }
    }
}
