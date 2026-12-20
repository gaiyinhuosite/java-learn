package io.github.gaiyinhuosite.library.repo;

import io.github.gaiyinhuosite.library.domain.Loan;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface LoanRepository extends JpaRepository<Loan, Long> {

    @Query("select count(l) from Loan l where l.member.id = :memberId and l.returnedOn is null")
    long countOpenByMember(@Param("memberId") long memberId);

    @Query("select count(l) from Loan l where l.member.id = :memberId and l.book.id = :bookId and l.returnedOn is null")
    long countOpenPair(@Param("memberId") long memberId, @Param("bookId") long bookId);

    @Query("select l from Loan l join fetch l.book join fetch l.member where l.member.id = :memberId order by l.id")
    List<Loan> findByMember(@Param("memberId") long memberId);

    @Query("select l from Loan l join fetch l.book join fetch l.member where l.id = :id")
    java.util.Optional<Loan> findFetched(@Param("id") long id);
}
