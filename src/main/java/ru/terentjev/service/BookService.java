package ru.terentjev.service;

import org.apache.commons.lang3.StringUtils;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.terentjev.exception.InvalidArgumentException;
import ru.terentjev.repository.BookRepository;
import ru.terentjev.repository.model.BookEntity;
import ru.terentjev.service.mapper.BookMapper;
import ru.terentjev.service.model.Book;
import ru.terentjev.service.model.Page;

import java.net.URI;
import java.text.MessageFormat;
import java.text.Normalizer;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
public class BookService {
    public static final String TYPE_NAME = Book.class.getSimpleName();
    public static final int DEFAULT_PAGE = 0;
    public static final int MAX_PAGE_SIZE = 100;
    private final BookRepository repository;

    public BookService(
            BookRepository repository
    ) {
        this.repository = repository;
    }

    @Transactional
    public Book save(Book item) {
        BookEntity mapped = BookMapper.mapper.to(item);
        BookEntity entity = mapped;
        if (mapped.id() != null) {
            entity = repository.findById(mapped.id())
                    .map(
                            existing -> BookMapper.mapper.copy(
                                    mapped,
                                    existing.createdAt(),
                                    existing.createdBy()
                            )
                    )
                    .orElse(mapped);
        }
        return BookMapper.mapper.from(repository.save(entity));
    }

    public Book findById(UUID id) throws InvalidArgumentException {
        return repository.findById(id)
                .map(BookMapper.mapper::from)
                .orElseThrow(
                        () -> new InvalidArgumentException(
                                MessageFormat.format("Not found {1} with id: {0}", id, TYPE_NAME)
                        )
                );
    }

    public Optional<Book> findByUri(URI uri) {
        return repository.findByUri(uri.toString())
                .map(BookMapper.mapper::from);
    }

    /**
     * Книги по списку идентификаторов, сохраняя порядок {@code ids}.
     * Отсутствующие идентификаторы пропускаются.
     */
    public List<Book> findByIds(Collection<UUID> ids) {
        Map<UUID, BookEntity> found = repository.findAllById(ids)
                .stream()
                .collect(Collectors.toMap(BookEntity::id, e -> e));
        return ids.stream()
                .map(found::get)
                .filter(Objects::nonNull)
                .map(BookMapper.mapper::from)
                .toList();
    }

    /**
     * Книги, чей URI содержит указанный путь. Схема URI не проверяется:
     * uri обычного файла начинается с file:/, а книги внутри архивов —
     * с scheme архиватора (zip:, в будущем другие), при этом путь архива
     * входит в URI книги как подстрока.
     *
     * Вхождение считается по границе: за путём должен следовать символ '/',
     * '!' (разделитель записи внутри архива) или конец URI, поэтому архив
     * не совпадает с одноимёнными соседями (1.zip и 2.zip).
     *
     * @param path закодированный путь в формате URI (например из Path.toUri())
     */
    public List<Book> findByUriContaining(String path) {
        try (Stream<BookEntity> stream = repository.findAllAsStream()) {
            return stream
                    .map(BookMapper.mapper::from)
                    .filter(
                            book -> containsPath(
                                    book.getUri()
                                            .toString(),
                                    path
                            )
                    )
                    .toList();
        }
    }

    private static boolean containsPath(String uri, String path) {
        int index = uri.indexOf(path);
        while (index >= 0) {
            int end = index + path.length();
            if (end == uri.length() || uri.charAt(end) == '/' || uri.charAt(end) == '!') {
                return true;
            }
            index = uri.indexOf(path, index + 1);
        }
        return false;
    }

    @Transactional
    public void delete(UUID id) {
        repository.deleteById(id);
    }

    public long count() {
        return repository.count();
    }

    /**
     * Ищет книги, похожие на загружаемую. Сначала подбираются кандидаты по отдельным
     * словам названия, затем они сортируются по близости названия. Если по названию
     * ничего не найдено, выполняется поиск по автору.
     *
     * @param title  название загружаемой книги
     * @param author автор загружаемой книги
     * @param limit  максимальное количество результатов
     */
    public List<Book> findSimilar(String title, String author, int limit) {
        int size = Math.min(Math.max(limit, 1), MAX_PAGE_SIZE);
        String normalized = normalize(title);
        List<String> titleTerms = terms(title);
        if (titleTerms.isEmpty()) {
            if (normalized.isEmpty()) {
                return List.of();
            }
            titleTerms = List.of(normalized);
        }
        List<String> terms = List.copyOf(titleTerms);
        Pageable pageable = PageRequest.of(
                0,
                Math.min(size * 5, MAX_PAGE_SIZE),
                Sort.by("title")
                        .ascending()
        );
        List<Book> candidates = candidates(terms, pageable);
        if (candidates.isEmpty() && StringUtils.isNotBlank(author)) {
            List<String> authorTerms = terms(author);
            if (!authorTerms.isEmpty()) {
                candidates = repository.searchAnyAuthor(authorTerms, pageable)
                        .stream()
                        .map(BookMapper.mapper::from)
                        .toList();
            }
        }
        return candidates.stream()
                .sorted(
                        Comparator.comparingInt(
                                (Book book) -> similarity(book, normalized, terms)
                        )
                                .reversed()
                                .thenComparing(Book::getTitle, String.CASE_INSENSITIVE_ORDER)
                )
                .limit(size)
                .toList();
    }

    private List<Book> candidates(List<String> terms, Pageable pageable) {
        return repository.searchAnyTitle(terms, pageable)
                .stream()
                .map(BookMapper.mapper::from)
                .toList();
    }

    /**
     * Приводит название к нижнему регистру и оставляет только буквы и цифры.
     */
    private static String normalize(String value) {
        if (value == null) {
            return "";
        }
        String lower = value.toLowerCase(Locale.ROOT)
                .replace('ё', 'е');
        return Normalizer.normalize(lower, Normalizer.Form.NFC)
                .replaceAll("[^\\p{L}\\p{N}]+", " ")
                .trim()
                .replaceAll("\\s+", " ");
    }

    private static List<String> terms(String value) {
        return Arrays.stream(normalize(value).split(" "))
                .filter(term -> term.length() >= 3)
                .distinct()
                .limit(6)
                .toList();
    }

    private static int similarity(Book book, String normalizedTitle, List<String> terms) {
        String candidate = normalize(book.getTitle());
        if (candidate.equals(normalizedTitle)) {
            return 1000;
        }
        if (candidate.startsWith(normalizedTitle)) {
            return 700;
        }
        if (candidate.contains(normalizedTitle)) {
            return 500;
        }
        long shared = terms.stream()
                .filter(candidate::contains)
                .count();
        return (int) (shared * 100 / terms.size());
    }

    public Page<Book> findAll(String q, int page, int pageSize) throws InvalidArgumentException {
        if (page < DEFAULT_PAGE) {
            throw new InvalidArgumentException(
                    MessageFormat.format("Номер страницы не может быть отрицательным: {0}", page)
            );
        }
        if (pageSize < 1 || pageSize > MAX_PAGE_SIZE) {
            throw new InvalidArgumentException(
                    MessageFormat.format(
                            "Размер страницы должен быть от 1 до {0}: {1}",
                            MAX_PAGE_SIZE,
                            pageSize
                    )
            );
        }
        Pageable p = PageRequest.of(
                page,
                pageSize,
                Sort.by("author", "title")
                        .ascending()
        );
        if (StringUtils.isBlank(q)) {
            return BookMapper.mapper.from(repository.findAll(p));
        } else {
            return BookMapper.mapper.from(repository.search(q, p));
        }
    }
}
