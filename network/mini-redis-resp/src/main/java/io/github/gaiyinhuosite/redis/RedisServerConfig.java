package io.github.gaiyinhuosite.redis;

import java.nio.file.Path;
import java.time.Duration;
import java.util.Objects;

/**
 * Bind address, expiry clock, AOF path, and protocol limits for {@link RedisServer}.
 *
 * <p>The event loop parks in {@code select} for at most {@code selectorTimeout}. When active
 * expiry is on, that is also how often idle connections get a sampling pass. A busy loop runs the
 * pass on every iteration.
 */
public final class RedisServerConfig {

    /** How hard the AOF tries to get bytes onto disk before the reply is sent. */
    public enum AofSync {
        /** {@code FileChannel.force} after every appended command group. */
        ALWAYS,
        /** Write the bytes and leave the flush to the operating system. */
        NO
    }

    private final String host;
    private final int port;
    private final Clock clock;
    private final Path aofPath;
    private final AofSync aofSync;
    private final boolean activeExpire;
    private final Duration selectorTimeout;
    private final int activeExpireSampleSize;
    private final int maxLineBytes;
    private final int maxBulkBytes;
    private final int maxArrayElements;
    private final int maxFrameBytes;
    private final int sendBufferBytes;

    private RedisServerConfig(
            String host,
            int port,
            Clock clock,
            Path aofPath,
            AofSync aofSync,
            boolean activeExpire,
            Duration selectorTimeout,
            int activeExpireSampleSize,
            int maxLineBytes,
            int maxBulkBytes,
            int maxArrayElements,
            int maxFrameBytes,
            int sendBufferBytes) {
        this.host = host;
        this.port = port;
        this.clock = clock;
        this.aofPath = aofPath;
        this.aofSync = aofSync;
        this.activeExpire = activeExpire;
        this.selectorTimeout = selectorTimeout;
        this.activeExpireSampleSize = activeExpireSampleSize;
        this.maxLineBytes = maxLineBytes;
        this.maxBulkBytes = maxBulkBytes;
        this.maxArrayElements = maxArrayElements;
        this.maxFrameBytes = maxFrameBytes;
        this.sendBufferBytes = sendBufferBytes;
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

    public Clock clock() {
        return clock;
    }

    /** Null when the process keeps data in memory only. */
    public Path aofPath() {
        return aofPath;
    }

    public AofSync aofSync() {
        return aofSync;
    }

    public boolean activeExpire() {
        return activeExpire;
    }

    public Duration selectorTimeout() {
        return selectorTimeout;
    }

    public int activeExpireSampleSize() {
        return activeExpireSampleSize;
    }

    public int maxLineBytes() {
        return maxLineBytes;
    }

    public int maxBulkBytes() {
        return maxBulkBytes;
    }

    public int maxArrayElements() {
        return maxArrayElements;
    }

    public int maxFrameBytes() {
        return maxFrameBytes;
    }

    /** Zero leaves the socket send buffer at the operating-system default. */
    public int sendBufferBytes() {
        return sendBufferBytes;
    }

    int selectorTimeoutMillis() {
        return (int) selectorTimeout.toMillis();
    }

    RespLimits limits() {
        return new RespLimits(maxLineBytes, maxBulkBytes, maxArrayElements, maxFrameBytes);
    }

    /** Defaults: loopback, ephemeral port, no AOF, active expiry on, 16 MiB bulks. */
    public static final class Builder {

        private static final int MAX_BULK = 64 * 1024 * 1024;
        private static final int MAX_FRAME = 128 * 1024 * 1024;

        private String host = "127.0.0.1";
        private int port;
        private Clock clock = Clock.SYSTEM;
        private Path aofPath;
        private AofSync aofSync = AofSync.ALWAYS;
        private boolean activeExpire = true;
        private Duration selectorTimeout = Duration.ofMillis(100);
        private int activeExpireSampleSize = 20;
        private int maxLineBytes = 64 * 1024;
        private int maxBulkBytes = 16 * 1024 * 1024;
        private int maxArrayElements = 1 << 20;
        private int maxFrameBytes = 32 * 1024 * 1024;
        private int sendBufferBytes;

        public Builder host(String host) {
            this.host = Objects.requireNonNull(host, "host");
            return this;
        }

        public Builder port(int port) {
            this.port = port;
            return this;
        }

        public Builder clock(Clock clock) {
            this.clock = Objects.requireNonNull(clock, "clock");
            return this;
        }

        public Builder aofPath(Path aofPath) {
            this.aofPath = aofPath;
            return this;
        }

        public Builder aofSync(AofSync aofSync) {
            this.aofSync = Objects.requireNonNull(aofSync, "aofSync");
            return this;
        }

        public Builder activeExpire(boolean activeExpire) {
            this.activeExpire = activeExpire;
            return this;
        }

        public Builder selectorTimeout(Duration selectorTimeout) {
            this.selectorTimeout = Objects.requireNonNull(selectorTimeout, "selectorTimeout");
            return this;
        }

        public Builder activeExpireSampleSize(int activeExpireSampleSize) {
            this.activeExpireSampleSize = activeExpireSampleSize;
            return this;
        }

        public Builder maxLineBytes(int maxLineBytes) {
            this.maxLineBytes = maxLineBytes;
            return this;
        }

        public Builder maxBulkBytes(int maxBulkBytes) {
            this.maxBulkBytes = maxBulkBytes;
            return this;
        }

        public Builder maxArrayElements(int maxArrayElements) {
            this.maxArrayElements = maxArrayElements;
            return this;
        }

        public Builder maxFrameBytes(int maxFrameBytes) {
            this.maxFrameBytes = maxFrameBytes;
            return this;
        }

        public Builder sendBufferBytes(int sendBufferBytes) {
            this.sendBufferBytes = sendBufferBytes;
            return this;
        }

        public RedisServerConfig build() {
            if (host.isBlank()) {
                throw new IllegalArgumentException("host");
            }
            if (port < 0 || port > 65535) {
                throw new IllegalArgumentException("port");
            }
            if (activeExpireSampleSize < 1) {
                throw new IllegalArgumentException("activeExpireSampleSize");
            }
            if (maxLineBytes < 16 || maxLineBytes > 1024 * 1024) {
                throw new IllegalArgumentException("maxLineBytes");
            }
            if (maxBulkBytes < 1 || maxBulkBytes > MAX_BULK) {
                throw new IllegalArgumentException("maxBulkBytes");
            }
            if (maxArrayElements < 1 || maxArrayElements > (1 << 20)) {
                throw new IllegalArgumentException("maxArrayElements");
            }
            if (maxFrameBytes < 1 || maxFrameBytes > MAX_FRAME) {
                throw new IllegalArgumentException("maxFrameBytes");
            }
            if ((long) maxBulkBytes + maxLineBytes > maxFrameBytes) {
                throw new IllegalArgumentException("maxFrameBytes");
            }
            if (sendBufferBytes < 0) {
                throw new IllegalArgumentException("sendBufferBytes");
            }
            requireMillis(selectorTimeout, "selectorTimeout");
            return new RedisServerConfig(
                    host,
                    port,
                    clock,
                    aofPath,
                    aofSync,
                    activeExpire,
                    selectorTimeout,
                    activeExpireSampleSize,
                    maxLineBytes,
                    maxBulkBytes,
                    maxArrayElements,
                    maxFrameBytes,
                    sendBufferBytes);
        }

        private static void requireMillis(Duration duration, String name) {
            long millis = duration.toMillis();
            if (millis <= 0L || millis > Integer.MAX_VALUE) {
                throw new IllegalArgumentException(name);
            }
        }
    }
}
