package io.github.gaiyinhuosite.library.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.LocalDate;

@Entity
@Table(name = "loans")
public class Loan {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "member_id", nullable = false)
    private Member member;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "book_id", nullable = false)
    private Book book;

    @Column(nullable = false)
    private LocalDate borrowedOn;

    @Column(nullable = false)
    private LocalDate dueOn;

    private LocalDate returnedOn;

    @Column(nullable = false)
    private long fineCents;

    protected Loan() {}

    public Loan(Member member, Book book, LocalDate borrowedOn, LocalDate dueOn) {
        this.member = member;
        this.book = book;
        this.borrowedOn = borrowedOn;
        this.dueOn = dueOn;
        this.fineCents = 0;
    }

    public Long getId() {
        return id;
    }

    public Member getMember() {
        return member;
    }

    public Book getBook() {
        return book;
    }

    public LocalDate getBorrowedOn() {
        return borrowedOn;
    }

    public LocalDate getDueOn() {
        return dueOn;
    }

    public LocalDate getReturnedOn() {
        return returnedOn;
    }

    public long getFineCents() {
        return fineCents;
    }

    public boolean open() {
        return returnedOn == null;
    }

    public void markReturned(LocalDate returnedOn, long fineCents) {
        this.returnedOn = returnedOn;
        this.fineCents = fineCents;
    }
}
