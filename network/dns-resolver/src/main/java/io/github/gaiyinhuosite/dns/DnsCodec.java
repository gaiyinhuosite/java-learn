package io.github.gaiyinhuosite.dns;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** RFC 1035 wire codec, including name compression pointers. */
public final class DnsCodec {

    public static final int CLASS_IN = 1;
    private static final int MAX_POINTER_JUMPS = 20;
    private static final int MAX_NAME_WIRE = 255;

    private DnsCodec() {
    }

    public static byte[] encode(DnsMessage message) {
        return encode(message, false);
    }

    public static byte[] encode(DnsMessage message, boolean compress) {
        ByteSink sink = new ByteSink();
        DnsHeader header = message.header();
        sink.u16(header.id());
        sink.u16(header.flags());
        sink.u16(message.questions().size());
        sink.u16(message.answers().size());
        sink.u16(message.authority().size());
        sink.u16(message.additional().size());

        Integer questionNameAt = null;
        for (DnsQuestion question : message.questions()) {
            if (compress && questionNameAt != null) {
                writePointer(sink, questionNameAt);
            } else {
                if (questionNameAt == null) {
                    questionNameAt = sink.size();
                }
                writeName(sink, question.name());
            }
            sink.u16(question.typeCode());
            sink.u16(question.clazz());
        }
        writeRecords(sink, message.answers(), compress, questionNameAt);
        writeRecords(sink, message.authority(), compress, questionNameAt);
        writeRecords(sink, message.additional(), compress, questionNameAt);
        return sink.toByteArray();
    }

    public static DnsMessage decode(byte[] packet) {
        ByteCursor cursor = new ByteCursor(packet);
        if (packet.length < 12) {
            throw new DnsException("DNS header is shorter than 12 bytes");
        }
        DnsHeader header = DnsHeader.decode(
                cursor.u16(), cursor.u16(), cursor.u16(), cursor.u16(), cursor.u16(), cursor.u16());
        List<DnsQuestion> questions = new ArrayList<>();
        for (int i = 0; i < header.questionCount(); i++) {
            String name = readName(cursor);
            int type = cursor.u16();
            int clazz = cursor.u16();
            questions.add(new DnsQuestion(name, RecordType.fromCode(type), type, clazz));
        }
        List<DnsRecord> answers = readRecords(cursor, header.answerCount());
        List<DnsRecord> authority = readRecords(cursor, header.authorityCount());
        List<DnsRecord> additional = readRecords(cursor, header.additionalCount());
        return new DnsMessage(header, questions, answers, authority, additional);
    }

    static void writeName(ByteSink sink, String name) {
        String normalized = DnsNames.normalize(name);
        if (".".equals(normalized)) {
            sink.u8(0);
            return;
        }
        int wire = 1;
        for (String label : normalized.split("\\.")) {
            byte[] bytes = label.getBytes(StandardCharsets.US_ASCII);
            if (bytes.length == 0 || bytes.length > 63) {
                throw new DnsException("invalid label: " + label);
            }
            wire += 1 + bytes.length;
            if (wire > MAX_NAME_WIRE) {
                throw new DnsException("encoded name longer than 255 bytes");
            }
            sink.u8(bytes.length);
            sink.bytes(bytes);
        }
        sink.u8(0);
    }

    static String readName(ByteCursor cursor) {
        List<String> labels = new ArrayList<>();
        Set<Integer> seen = new HashSet<>();
        int jumps = 0;
        int wire = 0;
        boolean jumped = false;
        int resume = -1;
        while (true) {
            int len = cursor.u8();
            if (len == 0) {
                break;
            }
            int kind = len & 0xC0;
            if (kind == 0xC0) {
                int offset = ((len & 0x3F) << 8) | cursor.u8();
                if (!jumped) {
                    resume = cursor.position();
                    jumped = true;
                }
                if (!seen.add(offset)) {
                    throw new DnsException("compression pointer loop at offset " + offset);
                }
                if (++jumps > MAX_POINTER_JUMPS) {
                    throw new DnsException("too many compression pointer jumps");
                }
                if (offset >= cursor.raw().length) {
                    throw new DnsException("compression pointer past end of message: " + offset);
                }
                cursor.position(offset);
                continue;
            }
            if (kind != 0) {
                throw new DnsException("reserved label type: " + kind);
            }
            if (len > 63) {
                throw new DnsException("label length " + len + " exceeds 63");
            }
            wire += 1 + len;
            if (wire > MAX_NAME_WIRE) {
                throw new DnsException("decoded name longer than 255 bytes");
            }
            byte[] label = cursor.bytes(len);
            labels.add(new String(label, StandardCharsets.US_ASCII).toLowerCase());
        }
        if (jumped) {
            cursor.position(resume);
        }
        if (labels.isEmpty()) {
            return ".";
        }
        return String.join(".", labels);
    }

    private static void writeRecords(ByteSink sink, List<DnsRecord> records, boolean compress, Integer questionNameAt) {
        for (DnsRecord record : records) {
            if (compress && questionNameAt != null && DnsNames.equal(record.name(), decodeNameAtQuestion(sink, questionNameAt))) {
                writePointer(sink, questionNameAt);
            } else if (compress && questionNameAt != null) {
                writeNameMaybePointer(sink, record.name(), questionNameAt);
            } else {
                writeName(sink, record.name());
            }
            sink.u16(record.typeCode());
            sink.u16(record.clazz());
            sink.u32(record.ttl());
            byte[] rdata = encodeRdata(record);
            sink.u16(rdata.length);
            sink.bytes(rdata);
        }
    }

    private static String decodeNameAtQuestion(ByteSink sink, int offset) {
        ByteCursor cursor = new ByteCursor(sink.toByteArray());
        cursor.position(offset);
        return readName(cursor);
    }

    private static void writeNameMaybePointer(ByteSink sink, String name, int questionNameAt) {
        String qname = decodeNameAtQuestion(sink, questionNameAt);
        if (DnsNames.equal(name, qname)) {
            writePointer(sink, questionNameAt);
        } else {
            writeName(sink, name);
        }
    }

    private static void writePointer(ByteSink sink, int offset) {
        if (offset > 0x3FFF) {
            throw new DnsException("compression offset too large: " + offset);
        }
        sink.u8(0xC0 | ((offset >> 8) & 0x3F));
        sink.u8(offset & 0xFF);
    }

    private static byte[] encodeRdata(DnsRecord record) {
        ByteSink rdata = new ByteSink();
        switch (record.type()) {
            case A -> {
                byte[] ip = ipv4(record.text());
                rdata.bytes(ip);
            }
            case AAAA -> rdata.bytes(ipv6(record.text()));
            case CNAME -> writeName(rdata, record.text());
            case MX -> {
                rdata.u16(record.preference() == null ? 0 : record.preference());
                writeName(rdata, record.text());
            }
            case TXT -> {
                if (record.strings().isEmpty()) {
                    rdata.u8(0);
                } else {
                    for (String part : record.strings()) {
                        byte[] bytes = part.getBytes(StandardCharsets.UTF_8);
                        if (bytes.length > 255) {
                            throw new DnsException("TXT string longer than 255 bytes");
                        }
                        rdata.u8(bytes.length);
                        rdata.bytes(bytes);
                    }
                }
            }
            case UNKNOWN -> rdata.bytes(record.raw());
        }
        return rdata.toByteArray();
    }

    private static List<DnsRecord> readRecords(ByteCursor cursor, int count) {
        List<DnsRecord> records = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            String name = readName(cursor);
            int typeCode = cursor.u16();
            int clazz = cursor.u16();
            long ttl = cursor.u32();
            int rdlength = cursor.u16();
            int start = cursor.position();
            RecordType type = RecordType.fromCode(typeCode);
            DnsRecord record = decodeRdata(cursor, name, type, typeCode, clazz, ttl, rdlength, start);
            if (cursor.position() != start + rdlength) {
                cursor.position(start + rdlength);
            }
            records.add(record);
        }
        return records;
    }

    private static DnsRecord decodeRdata(
            ByteCursor cursor,
            String name,
            RecordType type,
            int typeCode,
            int clazz,
            long ttl,
            int rdlength,
            int start) {
        byte[] raw = peek(cursor, rdlength);
        return switch (type) {
            case A -> {
                if (rdlength != 4) {
                    throw new DnsException("A record length must be 4");
                }
                byte[] ip = cursor.bytes(4);
                yield new DnsRecord(name, type, typeCode, clazz, ttl, ip, ipv4Text(ip), null, List.of());
            }
            case AAAA -> {
                if (rdlength != 16) {
                    throw new DnsException("AAAA record length must be 16");
                }
                byte[] ip = cursor.bytes(16);
                yield new DnsRecord(name, type, typeCode, clazz, ttl, ip, ipv6Text(ip), null, List.of());
            }
            case CNAME -> {
                String target = readName(cursor);
                yield new DnsRecord(name, type, typeCode, clazz, ttl, raw, target, null, List.of());
            }
            case MX -> {
                int preference = cursor.u16();
                String exchange = readName(cursor);
                yield new DnsRecord(name, type, typeCode, clazz, ttl, raw, exchange, preference, List.of());
            }
            case TXT -> {
                List<String> strings = new ArrayList<>();
                int end = start + rdlength;
                while (cursor.position() < end) {
                    int len = cursor.u8();
                    if (cursor.position() + len > end) {
                        throw new DnsException("TXT string exceeds RDLENGTH");
                    }
                    strings.add(new String(cursor.bytes(len), StandardCharsets.UTF_8));
                }
                yield DnsRecord.txt(name, ttl, strings);
            }
            case UNKNOWN -> {
                cursor.bytes(rdlength);
                yield new DnsRecord(name, type, typeCode, clazz, ttl, raw, null, null, List.of());
            }
        };
    }

    private static byte[] peek(ByteCursor cursor, int length) {
        int pos = cursor.position();
        byte[] raw = cursor.bytes(length);
        cursor.position(pos);
        return raw;
    }

    private static byte[] ipv4(String text) {
        try {
            byte[] bytes = InetAddress.getByName(text).getAddress();
            if (bytes.length != 4) {
                throw new DnsException("not an IPv4 address: " + text);
            }
            return bytes;
        } catch (UnknownHostException ex) {
            throw new DnsException("bad IPv4 address: " + text, ex);
        }
    }

    private static byte[] ipv6(String text) {
        try {
            byte[] bytes = InetAddress.getByName(text).getAddress();
            if (bytes.length != 16) {
                throw new DnsException("not an IPv6 address: " + text);
            }
            return bytes;
        } catch (UnknownHostException ex) {
            throw new DnsException("bad IPv6 address: " + text, ex);
        }
    }

    private static String ipv4Text(byte[] ip) {
        return (ip[0] & 0xFF) + "." + (ip[1] & 0xFF) + "." + (ip[2] & 0xFF) + "." + (ip[3] & 0xFF);
    }

    private static String ipv6Text(byte[] ip) {
        try {
            return InetAddress.getByAddress(ip).getHostAddress();
        } catch (UnknownHostException ex) {
            throw new DnsException("bad AAAA bytes", ex);
        }
    }
}
