package io.github.gaiyinhuosite.http;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;

/**
 * Reads requests off one socket until the peer, the idle timer, or shutdown says to stop.
 *
 * <p>404 and 405 leave the connection usable: the request was framed. A {@link ProtocolException}
 * closes it, because the leftover bytes are no longer a request boundary we can trust.
 */
final class ConnectionWorker implements Runnable {

    private final Socket socket;
    private final HttpServer server;

    ConnectionWorker(Socket socket, HttpServer server) {
        this.socket = socket;
        this.server = server;
    }

    @Override
    public void run() {
        LiveConnection live = new LiveConnection(socket);
        server.track(live);
        try {
            serve(live);
        } catch (IOException e) {
            // setup failed, or the peer reset the socket
        } finally {
            server.untrack(live);
            live.forceClose();
        }
    }

    void reject() {
        try {
            HttpResponse.text(503, "Service Unavailable", "unavailable")
                    .write(socket.getOutputStream(), "HTTP/1.1", false);
        } catch (IOException ignored) {
            // the client will see a reset instead of 503
        } finally {
            abandon();
        }
    }

    void abandon() {
        LiveConnection.closeQuietly(socket);
    }

    private void serve(LiveConnection live) throws IOException {
        RequestReader reader = new RequestReader(
                socket, socket.getInputStream(), server.config(), live::beginRequest);
        OutputStream out = socket.getOutputStream();
        while (!Thread.currentThread().isInterrupted()) {
            try {
                live.beginIdle(server.shuttingDownFlag());
            } catch (IOException closed) {
                return;
            }
            HttpRequest request;
            try {
                request = server.parser().parse(reader);
            } catch (IdleTimeoutException idle) {
                return;
            } catch (ProtocolException error) {
                discardPendingInput();
                writeQuietly(out, error.toResponse());
                return;
            } catch (IOException io) {
                return;
            }
            if (request == null) {
                return;
            }
            HttpResponse response = dispatch(request);
            if (response == null) {
                return;
            }
            boolean keepAlive = request.keepAlive() && !server.shuttingDownFlag().get();
            try {
                response.write(out, request.version(), keepAlive);
            } catch (IOException io) {
                return;
            }
            if (!keepAlive) {
                return;
            }
        }
    }

    private HttpResponse dispatch(HttpRequest request) {
        try {
            return server.router().dispatch(request);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return null;
        } catch (Exception failure) {
            return HttpResponse.text(500, "Internal Server Error", "error");
        }
    }

    /**
     * Data already sitting in the kernel receive buffer makes {@code close} send RST, and the peer
     * can lose the error response. Drop a bounded amount of what has already arrived. Bytes still
     * in flight, or a body larger than this, can still reset the connection.
     */
    private void discardPendingInput() {
        try {
            InputStream in = socket.getInputStream();
            byte[] scratch = new byte[1024];
            int budget = 8192;
            while (budget > 0) {
                int available = in.available();
                if (available <= 0) {
                    return;
                }
                int n = in.read(scratch, 0, Math.min(scratch.length, Math.min(available, budget)));
                if (n < 0) {
                    return;
                }
                budget -= n;
            }
        } catch (IOException ignored) {
            // the error response is still attempted
        }
    }

    private static void writeQuietly(OutputStream out, HttpResponse response) {
        try {
            response.write(out, "HTTP/1.1", false);
        } catch (IOException ignored) {
            // peer is already gone
        }
    }
}
