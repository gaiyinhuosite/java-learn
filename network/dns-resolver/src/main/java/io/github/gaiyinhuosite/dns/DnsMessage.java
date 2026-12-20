package io.github.gaiyinhuosite.dns;

import java.util.List;

public record DnsMessage(
        DnsHeader header,
        List<DnsQuestion> questions,
        List<DnsRecord> answers,
        List<DnsRecord> authority,
        List<DnsRecord> additional) {

    public DnsMessage {
        questions = List.copyOf(questions);
        answers = List.copyOf(answers);
        authority = List.copyOf(authority);
        additional = List.copyOf(additional);
    }

    public static DnsMessage query(int id, String name, RecordType type) {
        return new DnsMessage(
                DnsHeader.query(id),
                List.of(new DnsQuestion(name, type)),
                List.of(),
                List.of(),
                List.of());
    }
}
