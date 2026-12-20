package io.github.gaiyinhuosite.dns;

import java.util.List;

public record ResolveResult(
        String queryName,
        RecordType queryType,
        Rcode rcode,
        List<String> cnameChain,
        List<DnsRecord> records,
        boolean usedTcp) {

    public ResolveResult {
        cnameChain = List.copyOf(cnameChain);
        records = List.copyOf(records);
    }
}
