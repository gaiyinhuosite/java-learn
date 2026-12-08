package io.github.gaiyinhuosite.http;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.Socket;
import java.net.SocketTimeoutException;

/**
 * Bytes for one connection. Leftovers stay in {@code buf} so a read that pulls the next request
 * into the same TCP segment does not become part of this request's body.
 *
 * <p>The socket read timeout is {@code idleTimeout} until the first byte of a request arrives,
 * then {@code requestTimeout}. A timeout with nothing read yet is an idle close. A timeout after
 * that is 408. Both timeouts are per {@code read}, not a deadline for the whole message.
 */
final class RequestReader {

    private final Socket socket;
    private final InputStream in;
    private final int idleMillis;
    private final int requestMillis;
    private final Runnable onFirstByte;
    private final byte[] buf = new byte[4096];

    private int pos;
    private int limit;
    private int requestBytes;
    private boolean notified;

    RequestReader(Socket socket, InputStream in, HttpServerConfig config, Runnable onFirstByte) {
        this.socket = socket;
        this.in = in;
        this.idleMillis = config.idleTimeoutMillis();
        this.requestMillis = config.requestTimeoutMillis();
        this.onFirstByte = onFirstByte;
    }

    void startRequest() throws IOException {
        requestBytes = 0;
        notified = false;
        socket.setSoTimeout(idleMillis);
    }

    /**
     * One line without the trailing CRLF. Null means the peer closed before any byte of this line
     * and this request. {@code max} counts content bytes only.
     */
    byte[] readLine(int max, int tooLongStatus, String tooLongMessage)
            throws IOException, ProtocolException, IdleTimeoutException {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        while (true) {
            int b = next(line.size());
            if (b < 0) {
                if (line.size() == 0 && requestBytes == 0) {
                    return null;
                }
                throw ProtocolException.of(400, "unexpected eof");
            }
            if (b == '\n') {
                throw ProtocolException.of(400, "bare lf");
            }
            if (b == '\r') {
                int lf = next(line.size());
                if (lf != '\n') {
                    throw ProtocolException.of(400, "bare cr");
                }
                return line.toByteArray();
            }
            if (line.size() >= max) {
                throw ProtocolException.of(tooLongStatus, tooLongMessage);
            }
            line.write(b);
        }
    }

    /** Exactly {@code length} bytes. Zero returns an empty array and does not touch the socket. */
    byte[] readExact(int length) throws IOException, ProtocolException {
        if (length == 0) {
            return new byte[0];
        }
        byte[] out = new byte[length];
        int offset = 0;
        while (offset < length) {
            int have = limit - pos;
            if (have == 0) {
                int n;
                try {
                    n = in.read(buf);
                } catch (SocketTimeoutException e) {
                    throw ProtocolException.of(408, "timeout");
                }
                if (n < 0) {
                    throw ProtocolException.of(400, "short body");
                }
                if (n == 0) {
                    continue;
                }
                pos = 0;
                limit = n;
                have = n;
            }
            int take = Math.min(have, length - offset);
            System.arraycopy(buf, pos, out, offset, take);
            pos += take;
            offset += take;
        }
        return out;
    }

    private int next(int lineSize) throws IOException, ProtocolException, IdleTimeoutException {
        try {
            return readByte();
        } catch (SocketTimeoutException e) {
            if (lineSize == 0 && requestBytes == 0) {
                throw new IdleTimeoutException();
            }
            throw ProtocolException.of(408, "timeout");
        }
    }

    private int readByte() throws IOException {
        int b = pull();
        if (b < 0) {
            return -1;
        }
        if (!notified) {
            notified = true;
            onFirstByte.run();
            socket.setSoTimeout(requestMillis);
        }
        requestBytes++;
        return b;
    }

    private int pull() throws IOException {
        while (pos >= limit) {
            int n = in.read(buf);
            if (n < 0) {
                return -1;
            }
            if (n == 0) {
                continue;
            }
            pos = 0;
            limit = n;
        }
        return buf[pos++] & 0xff;
    }
}
