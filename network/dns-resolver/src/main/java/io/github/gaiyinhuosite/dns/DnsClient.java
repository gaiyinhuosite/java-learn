package io.github.gaiyinhuosite.dns;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.time.Duration;
import java.util.concurrent.ThreadLocalRandom;

/** UDP query with TCP fallback when the response has the TC bit set. */
public final class DnsClient {

    public record Answer(DnsMessage message, boolean usedTcp) {}

    private final InetAddress server;
    private final int port;
    private final Duration timeout;

    public DnsClient(String host, int port, Duration timeout) {
        try {
            this.server = InetAddress.getByName(host);
        } catch (IOException ex) {
            throw new DnsException("cannot resolve server host: " + host, ex);
        }
        if (port < 1 || port > 65535) {
            throw new DnsException("port out of range: " + port);
        }
        this.port = port;
        this.timeout = timeout;
    }

    public DnsMessage query(String name, RecordType type) {
        return queryDetailed(name, type).message();
    }

    public Answer queryDetailed(String name, RecordType type) {
        int id = ThreadLocalRandom.current().nextInt(0x10000);
        byte[] request = DnsCodec.encode(DnsMessage.query(id, name, type));
        DnsMessage udp = exchangeUdp(request, id);
        if (udp.header().truncated()) {
            return new Answer(exchangeTcp(request, id), true);
        }
        return new Answer(udp, false);
    }

    DnsMessage exchangeUdp(byte[] request, int id) {
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.setSoTimeout((int) timeout.toMillis());
            DatagramPacket out = new DatagramPacket(request, request.length, server, port);
            socket.send(out);
            byte[] buf = new byte[4096];
            DatagramPacket in = new DatagramPacket(buf, buf.length);
            socket.receive(in);
            byte[] packet = new byte[in.getLength()];
            System.arraycopy(in.getData(), in.getOffset(), packet, 0, in.getLength());
            return checkResponse(packet, id);
        } catch (IOException ex) {
            throw new DnsException("UDP query failed: " + ex.getMessage(), ex);
        }
    }

    DnsMessage exchangeTcp(byte[] request, int id) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(server, port), (int) timeout.toMillis());
            socket.setSoTimeout((int) timeout.toMillis());
            DataOutputStream out = new DataOutputStream(socket.getOutputStream());
            out.writeShort(request.length);
            out.write(request);
            out.flush();
            DataInputStream in = new DataInputStream(socket.getInputStream());
            int length = in.readUnsignedShort();
            if (length < 12) {
                throw new DnsException("TCP DNS response shorter than a header");
            }
            byte[] packet = in.readNBytes(length);
            if (packet.length != length) {
                throw new DnsException("TCP DNS response truncated on the stream");
            }
            return checkResponse(packet, id);
        } catch (IOException ex) {
            throw new DnsException("TCP query failed: " + ex.getMessage(), ex);
        }
    }

    private static DnsMessage checkResponse(byte[] packet, int id) {
        DnsMessage message = DnsCodec.decode(packet);
        if (message.header().id() != id) {
            throw new DnsException("response id " + message.header().id() + " does not match query id " + id);
        }
        if (!message.header().response()) {
            throw new DnsException("packet is not a response");
        }
        return message;
    }
}
