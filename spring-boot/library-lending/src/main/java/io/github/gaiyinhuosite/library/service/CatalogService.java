package io.github.gaiyinhuosite.library.service;

import io.github.gaiyinhuosite.library.LibraryProperties;
import io.github.gaiyinhuosite.library.domain.Book;
import io.github.gaiyinhuosite.library.domain.Member;
import io.github.gaiyinhuosite.library.error.ApiException;
import io.github.gaiyinhuosite.library.error.ErrorCode;
import io.github.gaiyinhuosite.library.repo.BookRepository;
import io.github.gaiyinhuosite.library.repo.LoanRepository;
import io.github.gaiyinhuosite.library.repo.MemberRepository;
import io.github.gaiyinhuosite.library.web.dto.BookResponse;
import io.github.gaiyinhuosite.library.web.dto.CreateBookRequest;
import io.github.gaiyinhuosite.library.web.dto.CreateMemberRequest;
import io.github.gaiyinhuosite.library.web.dto.LoanResponse;
import io.github.gaiyinhuosite.library.web.dto.MemberResponse;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class CatalogService {

    private final BookRepository books;
    private final MemberRepository members;
    private final LoanRepository loans;
    private final LibraryProperties properties;

    public CatalogService(
            BookRepository books, MemberRepository members, LoanRepository loans, LibraryProperties properties) {
        this.books = books;
        this.members = members;
        this.loans = loans;
        this.properties = properties;
    }

    public BookResponse createBook(CreateBookRequest request) {
        if (books.existsByIsbn(request.isbn())) {
            throw new ApiException(ErrorCode.DUPLICATE, "isbn already exists");
        }
        Book saved = books.save(new Book(request.isbn(), request.title().trim(), request.author().trim(), request.copies()));
        return BookResponse.of(saved);
    }

    @Transactional(readOnly = true)
    public BookResponse book(long id) {
        return BookResponse.of(books.findById(id).orElseThrow(() -> missingBook(id)));
    }

    @Transactional(readOnly = true)
    public List<BookResponse> books() {
        return books.findAllByOrderByIsbnAsc().stream().map(BookResponse::of).toList();
    }

    public MemberResponse createMember(CreateMemberRequest request) {
        if (members.existsByMemberNo(request.memberNo())) {
            throw new ApiException(ErrorCode.DUPLICATE, "member number already exists");
        }
        int maxLoans = request.maxLoans() == null ? properties.defaultMaxLoans() : request.maxLoans();
        Member saved = members.save(new Member(request.memberNo(), request.name().trim(), maxLoans));
        return MemberResponse.of(saved, 0);
    }

    @Transactional(readOnly = true)
    public MemberResponse member(long id) {
        Member member = members.findById(id).orElseThrow(() -> missingMember(id));
        return MemberResponse.of(member, loans.countOpenByMember(id));
    }

    @Transactional(readOnly = true)
    public List<LoanResponse> loansOf(long memberId) {
        if (!members.existsById(memberId)) {
            throw missingMember(memberId);
        }
        return loans.findByMember(memberId).stream().map(LoanResponse::of).toList();
    }

    private static ApiException missingBook(long id) {
        return new ApiException(ErrorCode.NOT_FOUND, "book " + id + " not found");
    }

    private static ApiException missingMember(long id) {
        return new ApiException(ErrorCode.NOT_FOUND, "member " + id + " not found");
    }
}
