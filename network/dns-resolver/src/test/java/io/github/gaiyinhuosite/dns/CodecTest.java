package io.github.gaiyinhuosite.dns;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HexFormat;
import java.util.List;
import org.junit.jupiter.api.Test;

class CodecTest {

    @Test
    void encodesAQueryWithTheRfcLayout() {
        byte[] packet = DnsCodec.encode(DnsMessage.query(0x1234, "example.com", RecordType.A));
        String hex = HexFormat.of().formatHex(packet);
        assertEquals(
                "123401000001000000000000076578616d706c6503636f6d0000010001",
                hex);
        DnsMessage decoded = DnsCodec.decode(packet);
        assertEquals(0x1234, decoded.header().id());
        assertTrue(decoded.header().recursionDesired());
        assertEquals("example.com", decoded.questions().get(0).name());
        assertEquals(RecordType.A, decoded.questions().get(0).type());
    }

    @Test
    void roundTripAnswerRecords() {
        DnsMessage response = new DnsMessage(
                new DnsHeader(7, true, 0, true, false, true, true, Rcode.NOERROR, 1, 4, 0, 0),
                List.of(new DnsQuestion("example.test", RecordType.A)),
                List.of(
                        DnsRecord.a("example.test", 60, "192.0.2.10"),
                        DnsRecord.aaaa("example.test", 60, "2001:db8::10"),
                        DnsRecord.mx("example.test", 30, 10, "mail.example.test"),
                        DnsRecord.txt("example.test", 30, List.of("v=demo1", "lab"))),
                List.of(),
                List.of());
        DnsMessage decoded = DnsCodec.decode(DnsCodec.encode(response));
        assertEquals("192.0.2.10", decoded.answers().get(0).text());
        assertEquals("2001:db8:0:0:0:0:0:10", decoded.answers().get(1).text());
        assertEquals(10, decoded.answers().get(2).preference());
        assertEquals("mail.example.test", decoded.answers().get(2).text());
        assertEquals(List.of("v=demo1", "lab"), decoded.answers().get(3).strings());
    }

    @Test
    void compressionPointerReusesTheQuestionName() {
        DnsMessage response = new DnsMessage(
                new DnsHeader(9, true, 0, true, false, true, true, Rcode.NOERROR, 1, 1, 0, 0),
                List.of(new DnsQuestion("www.example.test", RecordType.A)),
                List.of(DnsRecord.a("www.example.test", 20, "192.0.2.8")),
                List.of(),
                List.of());
        byte[] compressed = DnsCodec.encode(response, true);
        byte[] plain = DnsCodec.encode(response, false);
        assertTrue(compressed.length < plain.length);
        boolean sawPointer = false;
        for (int i = 0; i < compressed.length - 1; i++) {
            if ((compressed[i] & 0xC0) == 0xC0) {
                sawPointer = true;
                break;
            }
        }
        assertTrue(sawPointer);
        DnsMessage decoded = DnsCodec.decode(compressed);
        assertEquals("www.example.test", decoded.answers().get(0).name());
        assertEquals("192.0.2.8", decoded.answers().get(0).text());
    }

    @Test
    void decodesAFixedCompressedCnameSample() {
        // Header + question www.example.test A, answer CNAME with a pointer back to offset 12.
        byte[] packet = HexFormat.of().parseHex(
                "000181800001000100000000"
                        + "03777777076578616d706c6504746573740000010001"
                        + "c00c000500010000003c0002c00c");
        DnsMessage decoded = DnsCodec.decode(packet);
        assertEquals(RecordType.CNAME, decoded.answers().get(0).type());
        assertEquals("www.example.test", decoded.answers().get(0).name());
        assertEquals("www.example.test", decoded.answers().get(0).text());
    }

    @Test
    void rejectsPointerLoopsAndTruncatedPackets() {
        byte[] loop = HexFormat.of().parseHex(
                "000181800001000000000000c00c00010001");
        assertThrows(DnsException.class, () -> DnsCodec.decode(loop));

        assertThrows(DnsException.class, () -> DnsCodec.decode(new byte[] {0, 1, 2}));
    }

    @Test
    void namesAreCaseInsensitiveAndRejectEmptyLabels() {
        assertEquals("example.test", DnsNames.normalize("Example.TEST."));
        assertThrows(DnsException.class, () -> DnsNames.normalize("a..b"));
        byte[] packet = DnsCodec.encode(DnsMessage.query(1, "EXAMPLE.com", RecordType.MX));
        assertEquals("example.com", DnsCodec.decode(packet).questions().get(0).name());
        assertArrayEquals(
                DnsCodec.encode(DnsMessage.query(1, "example.com", RecordType.MX)),
                packet);
    }
}
