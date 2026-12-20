package io.github.gaiyinhuosite.dns;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ResolverTest {

    private FakeDnsServer server;
    private Resolver resolver;

    @BeforeEach
    void start() {
        server = new FakeDnsServer()
                .compress(true)
                .add(DnsRecord.a("example.test", 60, "192.0.2.10"))
                .add(DnsRecord.aaaa("example.test", 60, "2001:db8::10"))
                .add(DnsRecord.cname("www.example.test", 60, "example.test"))
                .add(DnsRecord.cname("alias.example.test", 60, "www.example.test"))
                .add(DnsRecord.cname("loop-a.example.test", 60, "loop-b.example.test"))
                .add(DnsRecord.cname("loop-b.example.test", 60, "loop-a.example.test"))
                .add(DnsRecord.mx("example.test", 60, 10, "mail.example.test"))
                .add(DnsRecord.txt("example.test", 60, List.of("v=demo1", "lab")));
        resolver = new Resolver(new DnsClient("127.0.0.1", server.port(), Duration.ofSeconds(2)));
    }

    @AfterEach
    void stop() {
        server.close();
    }

    @Test
    void queriesAAaaMxAndTxtOverUdp() {
        ResolveResult a = resolver.resolve("example.test", RecordType.A);
        assertEquals("192.0.2.10", a.records().get(0).text());
        assertEquals("2001:db8:0:0:0:0:0:10", resolver.resolve("example.test", RecordType.AAAA).records().get(0).text());
        ResolveResult mx = resolver.resolve("example.test", RecordType.MX);
        assertEquals(10, mx.records().get(0).preference());
        assertEquals("mail.example.test", mx.records().get(0).text());
        assertEquals(List.of("v=demo1", "lab"), resolver.resolve("example.test", RecordType.TXT).records().get(0).strings());
    }

    @Test
    void followsCnameChainUntilTheRequestedType() {
        ResolveResult result = resolver.resolve("alias.example.test", RecordType.A);
        assertEquals(List.of("alias.example.test -> www.example.test", "www.example.test -> example.test"), result.cnameChain());
        assertEquals("192.0.2.10", result.records().get(0).text());
    }

    @Test
    void cnameQueryDoesNotFollow() {
        ResolveResult result = resolver.resolve("www.example.test", RecordType.CNAME);
        assertEquals("example.test", result.records().get(0).text());
        assertTrue(result.cnameChain().isEmpty());
    }

    @Test
    void truncatedUdpRetriesOverTcp() {
        server.truncateUdp(true);
        ResolveResult result = resolver.resolve("example.test", RecordType.A);
        assertTrue(result.usedTcp());
        assertEquals("192.0.2.10", result.records().get(0).text());
    }

    @Test
    void nxdomainAndMissingType() {
        ResolveResult missing = resolver.resolve("no-such.example.test", RecordType.A);
        assertEquals(Rcode.NXDOMAIN, missing.rcode());
        ResolveResult nodata = resolver.resolve("example.test", RecordType.CNAME);
        assertEquals(Rcode.NOERROR, nodata.rcode());
        assertTrue(nodata.records().isEmpty());

        ResolveResult followedMx = resolver.resolve("www.example.test", RecordType.MX);
        assertEquals("mail.example.test", followedMx.records().get(0).text());
    }

    @Test
    void detectsCnameLoops() {
        DnsException ex = assertThrows(DnsException.class, () -> resolver.resolve("loop-a.example.test", RecordType.A));
        assertTrue(ex.getMessage().contains("CNAME loop"));
    }
}
