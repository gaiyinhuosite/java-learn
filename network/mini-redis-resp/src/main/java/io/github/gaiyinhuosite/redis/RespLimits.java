package io.github.gaiyinhuosite.redis;

/** Caps for one RESP2 value. A command has to fit in {@code maxFrameBytes}. */
final class RespLimits {

    final int maxLineBytes;
    final int maxBulkBytes;
    final int maxArrayElements;
    final int maxFrameBytes;

    RespLimits(int maxLineBytes, int maxBulkBytes, int maxArrayElements, int maxFrameBytes) {
        this.maxLineBytes = maxLineBytes;
        this.maxBulkBytes = maxBulkBytes;
        this.maxArrayElements = maxArrayElements;
        this.maxFrameBytes = maxFrameBytes;
    }

    static RespLimits defaults() {
        return new RespLimits(64 * 1024, 16 * 1024 * 1024, 1 << 20, 32 * 1024 * 1024);
    }
}
