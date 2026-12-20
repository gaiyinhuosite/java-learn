package io.github.gaiyinhuosite.dns;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Local stub server for tests and the demo. UDP and TCP share one port.
 * {@link #truncateUdp(boolean)} makes UDP answers set TC so the client must retry on TCP.
 */
public final class FakeDnsServer implements AutoCloseable {

    private final Map<String, List<DnsRecord>> zone = new ConcurrentHashMap<>();
    private final DatagramSocket udp;
    private final ServerSocket tcp;
    private final ExecutorService pool = Executors.newCachedThreadPool(r -> {
        Thread thread = new Thread(r, "fake-dns");
        thread.setDaemon(true);
        return thread;
    });
    private final AtomicBoolean running = new AtomicBoolean(true);
    private volatile boolean truncateUdp;
    private volatile boolean compress;

    public FakeDnsServer() {
        try {
            InetAddress loopback = InetAddress.getByName("127.0.0.1");
            this.tcp = new ServerSocket(0, 16, loopback);
            this.udp = new DatagramSocket(tcp.getLocalPort(), loopback);
        } catch (IOException ex) {
            throw new DnsException("cannot bind fake DNS server", ex);
        }
        pool.execute(this::serveUdp);
        pool.execute(this::serveTcp);
    }

    public int port() {
        return tcp.getLocalPort();
    }

    public FakeDnsServer truncateUdp(boolean truncate) {
        this.truncateUdp = truncate;
        return this;
    }

    public FakeDnsServer compress(boolean compress) {
        this.compress = compress;
        return this;
    }

    public FakeDnsServer add(DnsRecord record) {
        zone.computeIfAbsent(key(record.name()), ignored -> new ArrayList<>()).add(record);
        return this;
    }

    private void serveUdp() {
        byte[] buf = new byte[4096];
        while (running.get()) {
            try {
                DatagramPacket packet = new DatagramPacket(buf, buf.length);
                udp.receive(packet);
                byte[] request = new byte[packet.getLength()];
                System.arraycopy(packet.getData(), packet.getOffset(), request, 0, packet.getLength());
                byte[] response = answer(request, truncateUdp);
                DatagramPacket reply = new DatagramPacket(response, response.length, packet.getAddress(), packet.getPort());
                udp.send(reply);
            } catch (IOException ex) {
                if (running.get()) {
                    // keep serving unless the socket was closed
                }
            }
        }
    }

    private void serveTcp() {
        while (running.get()) {
            try {
                Socket socket = tcp.accept();
                pool.execute(() -> handleTcp(socket));
            } catch (IOException ex) {
                if (running.get()) {
                    // closed
                }
            }
        }
    }

    private void handleTcp(Socket socket) {
        try (socket) {
            DataInputStream in = new DataInputStream(socket.getInputStream());
            DataOutputStream out = new DataOutputStream(socket.getOutputStream());
            int length = in.readUnsignedShort();
            byte[] request = in.readNBytes(length);
            byte[] response = answer(request, false);
            out.writeShort(response.length);
            out.write(response);
            out.flush();
        } catch (IOException ignored) {
            // client closed
        }
    }

    byte[] answer(byte[] request, boolean truncate) {
        DnsMessage query = DnsCodec.decode(request);
        DnsQuestion question = query.questions().isEmpty()
                ? new DnsQuestion(".", RecordType.A)
                : query.questions().get(0);
        List<DnsRecord> answers = lookup(question);
        Rcode rcode = zone.containsKey(key(question.name())) || !answers.isEmpty() ? Rcode.NOERROR : Rcode.NXDOMAIN;
        if (truncate) {
            DnsHeader header = new DnsHeader(
                    query.header().id(),
                    true,
                    0,
                    true,
                    true,
                    query.header().recursionDesired(),
                    true,
                    rcode,
                    1,
                    0,
                    0,
                    0);
            return DnsCodec.encode(new DnsMessage(header, List.of(question), List.of(), List.of(), List.of()), compress);
        }
        DnsHeader header = new DnsHeader(
                query.header().id(),
                true,
                0,
                true,
                false,
                query.header().recursionDesired(),
                true,
                rcode,
                1,
                answers.size(),
                0,
                0);
        return DnsCodec.encode(new DnsMessage(header, List.of(question), answers, List.of(), List.of()), compress);
    }

    private List<DnsRecord> lookup(DnsQuestion question) {
        List<DnsRecord> stored = zone.getOrDefault(key(question.name()), List.of());
        List<DnsRecord> matched = new ArrayList<>();
        List<DnsRecord> cnames = new ArrayList<>();
        for (DnsRecord record : stored) {
            if (record.type() == question.type()) {
                matched.add(record);
            } else if (record.type() == RecordType.CNAME) {
                cnames.add(record);
            }
        }
        if (!matched.isEmpty()) {
            return matched;
        }
        return cnames;
    }

    private static String key(String name) {
        return DnsNames.normalize(name).toLowerCase(Locale.ROOT);
    }

    @Override
    public void close() {
        running.set(false);
        udp.close();
        try {
            tcp.close();
        } catch (IOException ignored) {
            // already closed
        }
        pool.shutdownNow();
    }
}
