package io.github.gaiyinhuosite.redis;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** Blocking RESP2 client used by the socket tests. */
final class RespClient implements AutoCloseable {

    private final Socket socket;
    private final InputStream in;
    private final OutputStream out;
    private final RespDecoder decoder = new RespDecoder();

    private RespClient(Socket socket, InputStream in, OutputStream out) {
        this.socket = socket;
        this.in = in;
        this.out = out;
    }

    static RespClient connect(int port) throws IOException {
        return connect(port, 0);
    }

    static RespClient connect(int port, int receiveBufferBytes) throws IOException {
        Socket socket = new Socket();
        try {
            if (receiveBufferBytes > 0) {
                socket.setReceiveBufferSize(receiveBufferBytes);
            }
            socket.connect(new InetSocketAddress("127.0.0.1", port), 2000);
            socket.setTcpNoDelay(true);
            socket.setSoTimeout(2000);
            return new RespClient(socket, socket.getInputStream(), socket.getOutputStream());
        } catch (IOException e) {
            socket.close();
            throw e;
        }
    }

    void setTimeoutMillis(int millis) throws IOException {
        socket.setSoTimeout(millis);
    }

    void writeRaw(byte[] data) throws IOException {
        out.write(data);
        out.flush();
    }

    RespValue read() throws IOException {
        byte[] buf = new byte[8192];
        while (true) {
            RespValue value = decoder.poll();
            if (value != null) {
                return value;
            }
            int n = in.read(buf);
            if (n < 0) {
                throw new EOFException("eof");
            }
            decoder.feed(Arrays.copyOf(buf, n), 0, n);
        }
    }

    RespValue call(String... args) throws IOException {
        byte[][] raw = new byte[args.length][];
        for (int i = 0; i < args.length; i++) {
            raw[i] = args[i].getBytes(StandardCharsets.US_ASCII);
        }
        return call(raw);
    }

    RespValue call(byte[]... args) throws IOException {
        writeRaw(RespValue.command(args));
        return read();
    }

    @Override
    public void close() throws IOException {
        socket.close();
    }
}
