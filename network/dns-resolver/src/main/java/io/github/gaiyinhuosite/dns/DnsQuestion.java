package io.github.gaiyinhuosite.dns;

public record DnsQuestion(String name, RecordType type, int typeCode, int clazz) {

    public static final int CLASS_IN = 1;

    public DnsQuestion(String name, RecordType type) {
        this(DnsNames.normalize(name), type, type.code(), CLASS_IN);
    }
}
