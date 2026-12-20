package io.github.gaiyinhuosite.library.service;

import io.github.gaiyinhuosite.library.LibraryProperties;
import io.github.gaiyinhuosite.library.domain.Book;
import io.github.gaiyinhuosite.library.domain.Loan;
import io.github.gaiyinhuosite.library.domain.Member;
import io.github.gaiyinhuosite.library.error.ApiException;
import io.github.gaiyinhuosite.library.error.ErrorCode;
import io.github.gaiyinhuosite.library.repo.LoanRepository;
import io.github.gaiyinhuosite.library.web.dto.LoanResponse;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class LendingService {

    private final EntityManager em;
    private final LoanRepository loans;
    private final LibraryProperties properties;
    private final Clock clock;

    public LendingService(EntityManager em, LoanRepository loans, LibraryProperties properties, Clock clock) {
        this.em = em;
        this.loans = loans;
        this.properties = properties;
        this.clock = clock;
    }

    public LoanResponse borrow(long memberId, long bookId) {
        Member member = lockMember(memberId);
        Book book = lockBook(bookId);
        if (loans.countOpenPair(memberId, bookId) > 0) {
            throw new ApiException(ErrorCode.ALREADY_BORROWED, "member already has this book");
        }
        if (loans.countOpenByMember(memberId) >= member.getMaxLoans()) {
            throw new ApiException(ErrorCode.LOAN_LIMIT, "loan limit is " + member.getMaxLoans());
        }
        if (book.getAvailableCopies() <= 0) {
            throw new ApiException(ErrorCode.NO_COPIES, "no copies of " + book.getIsbn());
        }
        book.borrowCopy();
        LocalDate today = LocalDate.now(clock);
        Loan saved = loans.save(new Loan(member, book, today, today.plusDays(properties.loanDays())));
        return LoanResponse.of(saved);
    }

    public LoanResponse giveBack(long loanId) {
        Loan loan = em.find(Loan.class, loanId, LockModeType.PESSIMISTIC_WRITE);
        if (loan == null) {
            throw new ApiException(ErrorCode.NOT_FOUND, "loan " + loanId + " not found");
        }
        if (!loan.open()) {
            throw new ApiException(ErrorCode.ALREADY_RETURNED, "loan " + loanId + " already returned");
        }
        Book book = lockBook(loan.getBook().getId());
        LocalDate today = LocalDate.now(clock);
        loan.markReturned(today, fineCents(loan.getDueOn(), today));
        book.returnCopy();
        return LoanResponse.of(loan);
    }

    @Transactional(readOnly = true)
    public LoanResponse loan(long id) {
        Loan loan = loans.findFetched(id)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "loan " + id + " not found"));
        return LoanResponse.of(loan);
    }

    long fineCents(LocalDate dueOn, LocalDate returnedOn) {
        long days = ChronoUnit.DAYS.between(dueOn, returnedOn);
        if (days <= 0) {
            return 0;
        }
        return days * properties.fineCentsPerDay();
    }

    private Member lockMember(long id) {
        Member member = em.find(Member.class, id, LockModeType.PESSIMISTIC_WRITE);
        if (member == null) {
            throw new ApiException(ErrorCode.NOT_FOUND, "member " + id + " not found");
        }
        return member;
    }

    private Book lockBook(long id) {
        Book book = em.find(Book.class, id, LockModeType.PESSIMISTIC_WRITE);
        if (book == null) {
            throw new ApiException(ErrorCode.NOT_FOUND, "book " + id + " not found");
        }
        return book;
    }
}
