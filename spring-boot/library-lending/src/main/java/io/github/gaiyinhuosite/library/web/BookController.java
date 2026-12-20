package io.github.gaiyinhuosite.library.web;

import io.github.gaiyinhuosite.library.service.CatalogService;
import io.github.gaiyinhuosite.library.web.dto.BookResponse;
import io.github.gaiyinhuosite.library.web.dto.CreateBookRequest;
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
@RequestMapping("/api/books")
public class BookController {

    private final CatalogService catalog;

    public BookController(CatalogService catalog) {
        this.catalog = catalog;
    }

    @PostMapping
    public ResponseEntity<BookResponse> create(@Valid @RequestBody CreateBookRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(catalog.createBook(request));
    }

    @GetMapping
    public List<BookResponse> list() {
        return catalog.books();
    }

    @GetMapping("/{id}")
    public BookResponse get(@PathVariable long id) {
        return catalog.book(id);
    }
}
