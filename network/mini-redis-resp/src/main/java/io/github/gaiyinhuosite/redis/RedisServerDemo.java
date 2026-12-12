package io.github.gaiyinhuosite.redis;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

/**
 * Starts a server, runs a short RESP script against it, prints one line per reply, and exits.
 * {@code --serve} leaves the process listening.
 */
public final class RedisServerDemo {

    public static void main(String[] args) throws Exception {
        Options options;
        try {
            options = parse(args);
        } catch (IllegalArgumentException e) {
            System.err.println(e.getMessage());
            usage();
            System.exit(2);
            return;
        }
        RedisServerConfig.Builder builder = RedisServerConfig.builder();
        if (options.port >= 0) {
            builder.port(options.port);
        }
        if (options.aof != null) {
            builder.aofPath(options.aof);
        }
        RedisServer server = RedisServer.start(builder.build());
        try {
            if (options.serve) {
                System.out.println("listening 127.0.0.1:" + server.port());
                Thread.currentThread().join();
            } else {
                runScript(server.port());
            }
        } finally {
            server.close();
        }
    }

    private static void runScript(int port) throws IOException {
        try (ScriptClient client = ScriptClient.connect(port)) {
            show(client.call("PING"));
            show(client.call("ECHO", "hello"));
            show(client.call("SET", "name", "redis"));
            show(client.call("GET", "name"));
            show(client.call("INCR", "hits"));
            show(client.call("INCR", "hits"));
            show(client.call("LPUSH", "queue", "c", "b", "a"));
            show(client.call("LRANGE", "queue", "0", "-1"));
            show(client.call("HSET", "user", "name", "ada"));
            show(client.call("HGET", "user", "name"));
        }
    }

    private static void show(RespValue value) {
        if (value.kind() == RespValue.Kind.ERROR) {
            throw new IllegalStateException(value.text());
        }
        switch (value.kind()) {
            case SIMPLE -> System.out.println(value.text());
            case INTEGER -> System.out.println(value.integer());
            case BULK -> System.out.println(new String(value.bulk(), StandardCharsets.UTF_8));
            case ARRAY -> {
                StringBuilder line = new StringBuilder();
                for (RespValue element : value.elements()) {
                    if (line.length() > 0) {
                        line.append(' ');
                    }
                    line.append(new String(element.bulk(), StandardCharsets.UTF_8));
                }
                System.out.println(line);
            }
            case ERROR -> throw new IllegalStateException(value.text());
            default -> throw new IllegalStateException(value.kind().name());
        }
    }

    private static Options parse(String[] args) {
        Options options = new Options();
        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            switch (arg) {
                case "--help" -> {
                    usage();
                    System.exit(0);
                }
                case "--serve" -> options.serve = true;
                case "--port" -> options.port = parsePort(next(args, ++i));
                case "--aof" -> options.aof = Path.of(next(args, ++i));
                default -> throw new IllegalArgumentException("unknown argument " + arg);
            }
        }
        return options;
    }

    private static String next(String[] args, int index) {
        if (index >= args.length) {
            throw new IllegalArgumentException("missing value");
        }
        return args[index];
    }

    private static int parsePort(String text) {
        int port;
        try {
            port = Integer.parseInt(text);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("port");
        }
        if (port < 0 || port > 65535) {
            throw new IllegalArgumentException("port");
        }
        return port;
    }

    private static void usage() {
        System.out.println("usage: RedisServerDemo [--port n] [--aof path] [--serve]");
    }

    private static final class Options {
        private int port = -1;
        private boolean serve;
        private Path aof;
    }

    private static final class ScriptClient implements AutoCloseable {
        private final Socket socket;
        private final InputStream in;
        private final RespDecoder decoder = new RespDecoder();

        private ScriptClient(Socket socket, InputStream in) {
            this.socket = socket;
            this.in = in;
        }

        static ScriptClient connect(int port) throws IOException {
            Socket socket = new Socket();
            try {
                socket.connect(new InetSocketAddress("127.0.0.1", port), 2000);
                socket.setTcpNoDelay(true);
                socket.setSoTimeout(2000);
                return new ScriptClient(socket, socket.getInputStream());
            } catch (IOException e) {
                socket.close();
                throw e;
            }
        }

        RespValue call(String... args) throws IOException {
            byte[][] raw = new byte[args.length][];
            for (int i = 0; i < args.length; i++) {
                raw[i] = args[i].getBytes(StandardCharsets.US_ASCII);
            }
            socket.getOutputStream().write(RespValue.command(raw));
            socket.getOutputStream().flush();
            return read();
        }

        private RespValue read() throws IOException {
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
                decoder.feed(buf, 0, n);
            }
        }

        @Override
        public void close() throws IOException {
            socket.close();
        }
    }
}
