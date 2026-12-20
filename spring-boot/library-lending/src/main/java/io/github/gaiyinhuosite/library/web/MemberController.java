package io.github.gaiyinhuosite.library.web;

import io.github.gaiyinhuosite.library.service.CatalogService;
import io.github.gaiyinhuosite.library.web.dto.CreateMemberRequest;
import io.github.gaiyinhuosite.library.web.dto.LoanResponse;
import io.github.gaiyinhuosite.library.web.dto.MemberResponse;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/members")
public class MemberController {

    private final CatalogService catalog;

    public MemberController(CatalogService catalog) {
        this.catalog = catalog;
    }

    @PostMapping
    public ResponseEntity<MemberResponse> create(@Valid @RequestBody CreateMemberRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(catalog.createMember(request));
    }

    @GetMapping("/{id}")
    public MemberResponse get(@PathVariable long id) {
        return catalog.member(id);
    }

    @GetMapping("/{id}/loans")
    public List<LoanResponse> loans(@PathVariable long id) {
        return catalog.loansOf(id);
    }
}
