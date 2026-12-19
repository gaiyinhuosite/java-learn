package io.github.gaiyinhuosite.library.repo;

import io.github.gaiyinhuosite.library.domain.Book;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BookRepository extends JpaRepository<Book, Long> {
    boolean existsByIsbn(String isbn);

    List<Book> findAllByOrderByIsbnAsc();
}
