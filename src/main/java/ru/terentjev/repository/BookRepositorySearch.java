package ru.terentjev.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import ru.terentjev.repository.model.BookEntity;

import java.util.Collection;

public interface BookRepositorySearch {
    Page<BookEntity> search(String q, Pageable pageable);

    /**
     * Ищет книги, в названии которых встречается хотя бы один из терминов.
     *
     * @param terms    поисковые термины
     * @param pageable постраничная выборка
     */
    Page<BookEntity> searchAnyTitle(Collection<String> terms, Pageable pageable);

    /**
     * Ищет книги, у которых в авторе встречается хотя бы один из терминов.
     *
     * @param terms    поисковые термины
     * @param pageable постраничная выборка
     */
    Page<BookEntity> searchAnyAuthor(Collection<String> terms, Pageable pageable);
}
