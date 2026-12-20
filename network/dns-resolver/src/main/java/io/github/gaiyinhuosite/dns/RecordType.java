package io.github.gaiyinhuosite.dns;

import java.util.Locale;

public enum RecordType {
    A(1),
    CNAME(5),
    MX(15),
    TXT(16),
    AAAA(28),
    UNKNOWN(-1);

    private final int code;

    RecordType(int code) {
        this.code = code;
    }

    public int code() {
        return code;
    }

    public static RecordType fromCode(int code) {
        for (RecordType type : values()) {
            if (type.code == code) {
                return type;
            }
        }
        return UNKNOWN;
    }

    public static RecordType parse(String name) {
        if (name == null) {
            throw new DnsException("record type is required");
        }
        return switch (name.trim().toUpperCase(Locale.ROOT)) {
            case "A" -> A;
            case "AAAA" -> AAAA;
            case "CNAME" -> CNAME;
            case "MX" -> MX;
            case "TXT" -> TXT;
            default -> throw new DnsException("unsupported record type: " + name);
        };
    }
}
