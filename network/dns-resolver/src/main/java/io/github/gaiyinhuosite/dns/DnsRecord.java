package io.github.gaiyinhuosite.dns;

import java.util.List;

/** One resource record. {@code data} is the decoded payload for the types this client understands. */
public record DnsRecord(
        String name,
        RecordType type,
        int typeCode,
        int clazz,
        long ttl,
        byte[] raw,
        String text,
        Integer preference,
        List<String> strings) {

    public DnsRecord {
        raw = raw == null ? new byte[0] : raw.clone();
        strings = strings == null ? List.of() : List.copyOf(strings);
    }

    public static DnsRecord a(String name, long ttl, String address) {
        return new DnsRecord(DnsNames.normalize(name), RecordType.A, RecordType.A.code(), 1, ttl, new byte[0], address, null, List.of());
    }

    public static DnsRecord aaaa(String name, long ttl, String address) {
        return new DnsRecord(DnsNames.normalize(name), RecordType.AAAA, RecordType.AAAA.code(), 1, ttl, new byte[0], address, null, List.of());
    }

    public static DnsRecord cname(String name, long ttl, String target) {
        return new DnsRecord(DnsNames.normalize(name), RecordType.CNAME, RecordType.CNAME.code(), 1, ttl, new byte[0], DnsNames.normalize(target), null, List.of());
    }

    public static DnsRecord mx(String name, long ttl, int preference, String exchange) {
        return new DnsRecord(DnsNames.normalize(name), RecordType.MX, RecordType.MX.code(), 1, ttl, new byte[0], DnsNames.normalize(exchange), preference, List.of());
    }

    public static DnsRecord txt(String name, long ttl, List<String> strings) {
        return new DnsRecord(DnsNames.normalize(name), RecordType.TXT, RecordType.TXT.code(), 1, ttl, new byte[0], String.join("", strings), null, strings);
    }

    public String display() {
        return switch (type) {
            case A, AAAA, CNAME -> text;
            case MX -> preference + " " + text;
            case TXT -> strings.stream().map(s -> "\"" + s + "\"").reduce((a, b) -> a + " " + b).orElse("\"\"");
            case UNKNOWN -> raw.length + " bytes";
        };
    }
}
