package ru.terentjev.service;

import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import ru.terentjev.config.DirectoryParameters;
import ru.terentjev.exception.InvalidArgumentException;
import ru.terentjev.service.model.Book;
import ru.terentjev.service.model.UploadPreview;
import ru.terentjev.service.model.UploadResult;
import ru.terentjev.service.render.Info;
import ru.terentjev.service.render.RenderFactory;
import ru.terentjev.util.IOUtil;
import ru.terentjev.util.fs.FileSystems;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * Загрузка книг через веб: файл сохраняется во временную папку, после определения
 * формата и метаданных пользователь добавляет его в библиотеку, при необходимости
 * указав подпапку.
 */
@Service
public class BookWebUploadService {
    private static final Logger log = LoggerFactory.getLogger(BookWebUploadService.class);
    /**
     * Тип архива, содержимое которого можно загрузить в библиотеку.
     */
    public static final String ARCHIVE_TYPE = "ZIP";
    private static final int SIMILAR_LIMIT = 10;
    private static final Duration TEMP_MAX_AGE = Duration.ofHours(24);
    private final Path books;
    private final Path temp;
    private final RenderFactory renderFactory;
    private final BookService bookService;
    private final BookUploadService bookUploadService;
    private final Clock clock;
    private final Map<UUID, PendingUpload> pending = new ConcurrentHashMap<>();

    public BookWebUploadService(
            DirectoryParameters directories,
            RenderFactory renderFactory,
            BookService bookService,
            BookUploadService bookUploadService,
            Clock clock
    ) {
        this.books = directories.books();
        this.temp = directories.temp();
        this.renderFactory = renderFactory;
        this.bookService = bookService;
        this.bookUploadService = bookUploadService;
        this.clock = clock;
    }

    /**
     * Сохраняет файл во временную папку и определяет его формат и метаданные.
     * Поток {@code content} не закрывается — это ответственность вызывающего кода.
     *
     * @param fileName оригинальное имя файла
     * @param content  содержимое файла
     */
    public UploadPreview upload(String fileName, InputStream content) throws IOException, InvalidArgumentException {
        if (content == null) {
            throw new InvalidArgumentException("Файл не выбран");
        }
        String name = sanitizeFileName(fileName);
        if (StringUtils.isBlank(name)) {
            throw new InvalidArgumentException("Не удалось определить имя файла");
        }
        String type = extension(Path.of(name));
        boolean archive = ARCHIVE_TYPE.equals(type);
        if (!archive && !renderFactory.supports(type)) {
            throw new InvalidArgumentException("Неподдерживаемый формат: " + name);
        }
        UUID id = UUID.randomUUID();
        Files.createDirectories(temp);
        Path file = temp.resolve(id + "." + type.toLowerCase(Locale.ROOT));
        try {
            Files.copy(content, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            Files.deleteIfExists(file);
            throw e;
        }
        try {
            Metadata metadata;
            if (archive) {
                metadata = archiveMetadata(file, name);
            } else {
                metadata = bookMetadata(file, name, type);
            }
            List<Book> similar = bookService.findSimilar(metadata.title(), metadata.author(), SIMILAR_LIMIT);
            pending.put(
                    id,
                    new PendingUpload(
                            file,
                            name,
                            clock.instant()
                    )
            );
            return new UploadPreview(
                    id,
                    name,
                    type,
                    metadata.title(),
                    metadata.author(),
                    metadata.sequenceName(),
                    metadata.sequenceNumber(),
                    Files.size(file),
                    archive,
                    metadata.booksCount(),
                    similar
            );
        } catch (IOException | InvalidArgumentException | RuntimeException e) {
            Files.deleteIfExists(file);
            throw e;
        }
    }

    /**
     * Добавляет загруженный файл в библиотеку.
     *
     * @param id     идентификатор загрузки
     * @param folder подпапка библиотеки, пустое значение — корень
     */
    public UploadResult commit(UUID id, String folder) throws IOException, InvalidArgumentException {
        PendingUpload upload = pending.get(id);
        if (upload == null) {
            throw new InvalidArgumentException("Загрузка не найдена или устарела");
        }
        if (Files.notExists(upload.file())) {
            pending.remove(id);
            throw new InvalidArgumentException("Временный файл загрузки не найден");
        }
        Path directory = directory(folder);
        Path target = uniqueTarget(directory, upload.fileName());
        Path partial = directory.resolve("." + UUID.randomUUID() + ".upload");
        try {
            Files.copy(upload.file(), partial, StandardCopyOption.REPLACE_EXISTING);
            Files.move(partial, target);
        } catch (IOException | RuntimeException e) {
            Files.deleteIfExists(partial);
            throw e;
        }
        List<Book> books;
        try {
            books = bookUploadService.processAndGet(target);
        } catch (IOException | RuntimeException e) {
            Files.deleteIfExists(target);
            throw e;
        }
        Files.deleteIfExists(upload.file());
        pending.remove(id);
        log.info("Uploaded file {} added to {}.", upload.fileName(), target);
        return new UploadResult(relative(directory), books);
    }

    /**
     * Удаляет временный файл загрузки.
     *
     * @return {@code true}, если файл был удалён
     */
    public boolean cancel(UUID id) throws IOException {
        PendingUpload upload = pending.remove(id);
        if (upload == null) {
            return false;
        }
        return Files.deleteIfExists(upload.file());
    }

    /**
     * Существующие подпапки библиотеки.
     */
    public List<String> folders() throws IOException {
        if (Files.notExists(books)) {
            return List.of();
        }
        try (Stream<Path> walk = Files.walk(books)) {
            return walk.filter(Files::isDirectory)
                    .filter(directory -> !directory.equals(books))
                    .filter(directory -> !isHidden(directory))
                    .map(books::relativize)
                    .map(
                            directory -> directory.toString()
                                    .replace(File.separatorChar, '/')
                    )
                    .sorted()
                    .toList();
        }
    }

    /**
     * Удаляет временные файлы, которые не были добавлены в библиотеку.
     */
    @Scheduled(fixedDelayString = "${application.upload.cleanup-interval:1h}")
    public void cleanup() {
        Instant threshold = clock.instant()
                .minus(TEMP_MAX_AGE);
        pending.entrySet()
                .removeIf(entry -> removeExpiredPending(entry, threshold));
        if (Files.notExists(temp)) {
            return;
        }
        try (Stream<Path> files = Files.list(temp)) {
            for (Path file : files.toList()) {
                try {
                    if (isExpiredFile(file, threshold)) {
                        Files.deleteIfExists(file);
                    }
                } catch (IOException e) {
                    log.warn("Failed to delete temporary file {}.", file, e);
                }
            }
        } catch (IOException e) {
            log.warn("Failed to list temporary directory {}.", temp, e);
        }
    }

    /**
     * Удаляет временный файл незавершённой загрузки, если он устарел.
     *
     * @return {@code true}, если запись устарела и её нужно убрать из {@code pending}
     */
    private boolean removeExpiredPending(Map.Entry<UUID, PendingUpload> entry, Instant threshold) {
        PendingUpload upload = entry.getValue();
        if (!upload.createdAt()
                .isBefore(threshold)) {
            return false;
        }
        deleteQuietly(upload.file());
        return true;
    }

    /**
     * Проверяет, что временный файл является обычным файлом и устарел.
     */
    private static boolean isExpiredFile(Path file, Instant threshold) throws IOException {
        return Files.isRegularFile(file) &&
                Files.getLastModifiedTime(file)
                        .toInstant()
                        .isBefore(threshold);
    }

    private Metadata bookMetadata(Path file, String fileName, String type) throws IOException {
        Info info = IOUtil.readFile(
                file,
                is -> renderFactory.getRender(type)
                        .info(is)
        );
        return metadata(info, stripExtension(fileName), 1);
    }

    private Metadata archiveMetadata(Path file, String fileName) throws IOException, InvalidArgumentException {
        try (FileSystem fs = FileSystems.newFileSystem(file)) {
            if (fs == null) {
                throw new InvalidArgumentException("Неподдерживаемый архив: " + fileName);
            }
            Path root = fs.getPath("/");
            List<Path> booksInArchive;
            try (Stream<Path> walk = Files.walk(root)) {
                booksInArchive = walk.filter(Files::isRegularFile)
                        .filter(path -> !isHidden(path))
                        .filter(path -> renderFactory.supports(extension(path)))
                        .toList();
            }
            if (booksInArchive.isEmpty()) {
                throw new InvalidArgumentException("В архиве не найдено книг поддерживаемых форматов");
            }
            for (Path book : booksInArchive) {
                try {
                    String type = extension(book);
                    Info info = IOUtil.readFile(
                            book,
                            is -> renderFactory.getRender(type)
                                    .info(is)
                    );
                    return metadata(info, stripExtension(fileName), booksInArchive.size());
                } catch (IOException | RuntimeException e) {
                    log.warn("Failed to read metadata of {} in archive {}.", book, fileName, e);
                }
            }
            return new Metadata(stripExtension(fileName), null, null, null, booksInArchive.size());
        }
    }

    private static Metadata metadata(Info info, String fallbackTitle, int booksCount) {
        String title = info == null ? null : StringUtils.trimToNull(info.getTitle());
        String author = info == null ? null : StringUtils.trimToNull(info.getAuthor());
        String sequenceName = info == null ? null : StringUtils.trimToNull(info.getSequenceName());
        Integer sequenceNumber = info == null ? null : info.getSequenceNumber();
        return new Metadata(
                StringUtils.defaultIfBlank(title, fallbackTitle),
                author,
                sequenceName,
                sequenceNumber,
                booksCount
        );
    }

    private Path directory(String folder) throws IOException, InvalidArgumentException {
        String value = StringUtils.trimToEmpty(folder)
                .replace('\\', '/');
        value = StringUtils.strip(value, "/");
        if (value.isEmpty()) {
            Files.createDirectories(books);
            return books;
        }
        Path relative = Path.of(value)
                .normalize();
        if (relative.isAbsolute() || relative.getNameCount() == 0) {
            throw new InvalidArgumentException("Некорректная подпапка: " + folder);
        }
        for (Path part : relative) {
            validateName(part.toString(), "подпапки");
        }
        Path directory = books.resolve(relative)
                .normalize();
        if (!directory.startsWith(books)) {
            throw new InvalidArgumentException("Подпапка выходит за пределы библиотеки: " + folder);
        }
        Files.createDirectories(directory);
        return directory;
    }

    private static void validateName(String name, String description) throws InvalidArgumentException {
        if (StringUtils.isBlank(name) ||
                ".".equals(name) ||
                "..".equals(name) ||
                name.chars()
                        .anyMatch(character -> character < 32) ||
                name.matches(".*[<>:\"|?*].*")) {
            throw new InvalidArgumentException("Некорректное имя " + description + ": " + name);
        }
    }

    private static Path uniqueTarget(Path directory, String fileName) {
        Path target = directory.resolve(fileName);
        if (Files.notExists(target)) {
            return target;
        }
        String extension = StringUtils.substringAfterLast(fileName, ".");
        String base = StringUtils.substringBeforeLast(fileName, ".");
        if (StringUtils.isBlank(base)) {
            base = fileName;
            extension = "";
        }
        String suffix = StringUtils.isBlank(extension) ? "" : "." + extension;
        for (int index = 1; index < 10_000; index++) {
            target = directory.resolve(base + " (" + index + ")" + suffix);
            if (Files.notExists(target)) {
                return target;
            }
        }
        throw new IllegalStateException("Не удалось подобрать имя файла: " + fileName);
    }

    private String relative(Path directory) {
        Path relative = books.relativize(directory);
        return relative.toString()
                .replace(File.separatorChar, '/');
    }

    private static String sanitizeFileName(String value) {
        if (value == null) {
            return "";
        }
        String name = value.replace('\\', '/');
        int slash = name.lastIndexOf('/');
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        name = name.replaceAll("\\p{Cntrl}", "")
                .replaceAll("[<>:\"|?*]", "_")
                .trim();
        name = StringUtils.stripStart(name, ".");
        return name;
    }

    private static String extension(Path path) {
        Path fileName = path.getFileName();
        if (fileName == null) {
            return "";
        }
        return StringUtils.substringAfterLast(fileName.toString(), ".")
                .toUpperCase(Locale.ROOT);
    }

    private static String stripExtension(String fileName) {
        return StringUtils.defaultIfEmpty(
                StringUtils.substringBeforeLast(fileName, "."),
                fileName
        );
    }

    private static boolean isHidden(Path path) {
        Path name = path.getFileName();
        return name != null && name.toString()
                .startsWith(".");
    }

    private void deleteQuietly(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            log.warn("Failed to delete temporary file {}.", file, e);
        }
    }

    private record PendingUpload(Path file, String fileName, Instant createdAt) {
    }

    private record Metadata(
            String title,
            String author,
            String sequenceName,
            Integer sequenceNumber,
            int booksCount
    ) {
    }
}
