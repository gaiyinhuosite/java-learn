package io.github.gaiyinhuosite.dns;

public enum Rcode {
    NOERROR(0),
    FORMERR(1),
    SERVFAIL(2),
    NXDOMAIN(3),
    NOTIMP(4),
    REFUSED(5),
    UNKNOWN(-1);

    private final int code;

    Rcode(int code) {
        this.code = code;
    }

    public int code() {
        return code;
    }

    public static Rcode fromCode(int code) {
        for (Rcode rcode : values()) {
            if (rcode.code == code) {
                return rcode;
            }
        }
        return UNKNOWN;
    }
}
