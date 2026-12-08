package io.github.gaiyinhuosite.http;

import java.io.IOException;
import java.net.Socket;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * One accepted socket and whether its worker is inside a request.
 *
 * <p>Shutdown closes sockets that are waiting for bytes. A socket that has already seen a byte of
 * the current request stays open until the grace period ends. {@code busy} flips only while this
 * lock is held, and the shutdown sweep takes the same lock, so the two decisions don't pass each
 * other.
 */
final class LiveConnection {

    private final Socket socket;
    private boolean busy;
    private boolean abandoned;

    LiveConnection(Socket socket) {
        this.socket = socket;
    }

    void beginIdle(AtomicBoolean shuttingDown) throws IOException {
        synchronized (this) {
            if (shuttingDown.get() || abandoned) {
                abandoned = true;
                closeQuietly(socket);
                throw new IOException("closed");
            }
            busy = false;
        }
    }

    void beginRequest() {
        synchronized (this) {
            busy = true;
        }
    }

    void closeIfIdle() {
        synchronized (this) {
            if (!busy) {
                abandoned = true;
                closeQuietly(socket);
            }
        }
    }

    void forceClose() {
        synchronized (this) {
            abandoned = true;
            closeQuietly(socket);
        }
    }

    static void closeQuietly(Socket socket) {
        try {
            socket.close();
        } catch (IOException ignored) {
            // already closed, or the peer went away
        }
    }
}
