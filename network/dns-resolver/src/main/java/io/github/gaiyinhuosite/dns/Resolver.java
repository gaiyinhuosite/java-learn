package io.github.gaiyinhuosite.dns;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Asks one server, then follows CNAME answers with another query when the
 * requested type is not already in the response.
 */
public final class Resolver {

    public static final int MAX_CNAME_HOPS = 8;

    private final DnsClient client;

    public Resolver(DnsClient client) {
        this.client = client;
    }

    public ResolveResult resolve(String name, RecordType type) {
        String origin = DnsNames.normalize(name);
        String current = origin;
        List<String> chain = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        boolean usedTcp = false;
        for (int hop = 0; hop <= MAX_CNAME_HOPS; hop++) {
            if (!seen.add(current)) {
                throw new DnsException("CNAME loop at " + current);
            }
            DnsClient.Answer answer = client.queryDetailed(current, type);
            usedTcp = usedTcp || answer.usedTcp();
            DnsMessage response = answer.message();
            Rcode rcode = response.header().rcode();
            if (rcode == Rcode.NXDOMAIN) {
                return new ResolveResult(origin, type, rcode, chain, List.of(), usedTcp);
            }
            if (rcode != Rcode.NOERROR) {
                throw new DnsException("server returned " + rcode);
            }
            List<DnsRecord> matched = recordsOfType(response.answers(), current, type);
            if (!matched.isEmpty()) {
                return new ResolveResult(origin, type, rcode, chain, matched, usedTcp);
            }
            if (type == RecordType.CNAME) {
                return new ResolveResult(origin, type, rcode, chain, List.of(), usedTcp);
            }
            String cname = firstCname(response.answers(), current);
            if (cname == null) {
                return new ResolveResult(origin, type, rcode, chain, List.of(), usedTcp);
            }
            chain.add(current + " -> " + cname);
            List<DnsRecord> already = recordsOfType(response.answers(), cname, type);
            if (!already.isEmpty()) {
                return new ResolveResult(origin, type, rcode, chain, already, usedTcp);
            }
            current = cname;
        }
        throw new DnsException("CNAME chain longer than " + MAX_CNAME_HOPS);
    }

    private static List<DnsRecord> recordsOfType(List<DnsRecord> answers, String name, RecordType type) {
        List<DnsRecord> matched = new ArrayList<>();
        for (DnsRecord record : answers) {
            if (record.type() == type && DnsNames.equal(record.name(), name)) {
                matched.add(record);
            }
        }
        return matched;
    }

    private static String firstCname(List<DnsRecord> answers, String name) {
        for (DnsRecord record : answers) {
            if (record.type() == RecordType.CNAME && DnsNames.equal(record.name(), name)) {
                return record.text();
            }
        }
        return null;
    }
}
