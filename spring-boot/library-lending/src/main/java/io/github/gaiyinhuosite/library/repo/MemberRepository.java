package io.github.gaiyinhuosite.library.repo;

import io.github.gaiyinhuosite.library.domain.Member;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MemberRepository extends JpaRepository<Member, Long> {
    boolean existsByMemberNo(String memberNo);
}
