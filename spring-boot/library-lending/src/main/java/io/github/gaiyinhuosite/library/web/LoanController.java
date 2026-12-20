package io.github.gaiyinhuosite.library.web;

import io.github.gaiyinhuosite.library.service.LendingService;
import io.github.gaiyinhuosite.library.web.dto.BorrowRequest;
import io.github.gaiyinhuosite.library.web.dto.LoanResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/loans")
public class LoanController {

    private final LendingService lending;

    public LoanController(LendingService lending) {
        this.lending = lending;
    }

    @PostMapping
    public ResponseEntity<LoanResponse> borrow(@Valid @RequestBody BorrowRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(lending.borrow(request.memberId(), request.bookId()));
    }

    @GetMapping("/{id}")
    public LoanResponse get(@PathVariable long id) {
        return lending.loan(id);
    }

    @PostMapping("/{id}/return")
    public LoanResponse giveBack(@PathVariable long id) {
        return lending.giveBack(id);
    }
}
