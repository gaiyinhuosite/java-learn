package io.github.gaiyinhuosite.library.web.dto;

import io.github.gaiyinhuosite.library.domain.Loan;
import java.time.LocalDate;

public record LoanResponse(
        long id,
        long memberId,
        long bookId,
        String isbn,
        String title,
        LocalDate borrowedOn,
        LocalDate dueOn,
        LocalDate returnedOn,
        long fineCents) {

    public static LoanResponse of(Loan loan) {
        return new LoanResponse(
                loan.getId(),
                loan.getMember().getId(),
                loan.getBook().getId(),
                loan.getBook().getIsbn(),
                loan.getBook().getTitle(),
                loan.getBorrowedOn(),
                loan.getDueOn(),
                loan.getReturnedOn(),
                loan.getFineCents());
    }
}
