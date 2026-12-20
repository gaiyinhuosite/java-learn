package io.github.gaiyinhuosite.library.web.dto;

import io.github.gaiyinhuosite.library.domain.Member;

public record MemberResponse(long id, String memberNo, String name, int maxLoans, long openLoans) {

    public static MemberResponse of(Member member, long openLoans) {
        return new MemberResponse(member.getId(), member.getMemberNo(), member.getName(), member.getMaxLoans(), openLoans);
    }
}
