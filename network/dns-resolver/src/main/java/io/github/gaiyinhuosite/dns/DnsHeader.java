package io.github.gaiyinhuosite.dns;

/** 12-byte DNS header. Flag bits follow RFC 1035 section 4.1.1. */
public record DnsHeader(
        int id,
        boolean response,
        int opcode,
        boolean authoritative,
        boolean truncated,
        boolean recursionDesired,
        boolean recursionAvailable,
        Rcode rcode,
        int questionCount,
        int answerCount,
        int authorityCount,
        int additionalCount) {

    public static DnsHeader query(int id) {
        return new DnsHeader(id, false, 0, false, false, true, false, Rcode.NOERROR, 1, 0, 0, 0);
    }

    public int flags() {
        int flags = 0;
        if (response) {
            flags |= 0x8000;
        }
        flags |= (opcode & 0xF) << 11;
        if (authoritative) {
            flags |= 0x0400;
        }
        if (truncated) {
            flags |= 0x0200;
        }
        if (recursionDesired) {
            flags |= 0x0100;
        }
        if (recursionAvailable) {
            flags |= 0x0080;
        }
        flags |= rcode.code() & 0xF;
        return flags;
    }

    public static DnsHeader decode(int id, int flags, int qd, int an, int ns, int ar) {
        return new DnsHeader(
                id,
                (flags & 0x8000) != 0,
                (flags >> 11) & 0xF,
                (flags & 0x0400) != 0,
                (flags & 0x0200) != 0,
                (flags & 0x0100) != 0,
                (flags & 0x0080) != 0,
                Rcode.fromCode(flags & 0xF),
                qd,
                an,
                ns,
                ar);
    }
}
