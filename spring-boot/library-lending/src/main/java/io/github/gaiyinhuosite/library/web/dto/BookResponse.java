package io.github.gaiyinhuosite.library.web.dto;

import io.github.gaiyinhuosite.library.domain.Book;

public record BookResponse(
        long id, String isbn, String title, String author, int totalCopies, int availableCopies) {

    public static BookResponse of(Book book) {
        return new BookResponse(
                book.getId(),
                book.getIsbn(),
                book.getTitle(),
                book.getAuthor(),
                book.getTotalCopies(),
                book.getAvailableCopies());
    }
}
