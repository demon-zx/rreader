package ru.terentjev.service;

import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.function.FailableConsumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Service;

import ru.terentjev.config.DirectoryParameters;
import ru.terentjev.service.model.Book;
import ru.terentjev.service.model.ProcessResult;
import ru.terentjev.service.render.Info;
import ru.terentjev.service.render.Render;
import ru.terentjev.service.render.RenderFactory;
import ru.terentjev.util.IOUtil;
import ru.terentjev.util.fs.FileSystems;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;

@Service
@Order(1)
public class BookUploadService implements FirstRunService {
    private static final Logger log = LoggerFactory.getLogger(BookUploadService.class);
    private final Path pathBooks;
    private final BookService bookService;
    private final ProcessedFileService processedFileService;
    private final RenderFactory renderFactory;
    private final AtomicBoolean scanning = new AtomicBoolean();
    private final ReentrantLock processLock = new ReentrantLock();
    private final ExecutorService scanExecutor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "library-scan");
        thread.setDaemon(true);
        return thread;
    });

    public BookUploadService(
            DirectoryParameters directoryParameters,
            BookService bookService,
            ProcessedFileService processedFileService,
            RenderFactory renderFactory
    ) throws IOException {
        this.pathBooks = directoryParameters.books();
        this.bookService = bookService;
        this.processedFileService = processedFileService;
        this.renderFactory = renderFactory;
    }

    private void walk(Path path, FailableConsumer<Path, IOException> fileConsumer) {
        log.info("Scanning books in {}.", path);
        try (var filesStream = Files.walk(path)) {
            List<Path> files = filesStream.filter(Files::isRegularFile)
                    // скрытые файлы — незавершённые загрузки и служебные файлы
                    .filter(file -> !isHidden(file))
                    .toList();
            for (Path file : files) {
                fileConsumer.accept(file);
            }
            log.info("Scanning {} complete.", path);
        } catch (IOException e) {
            log.error("Scanning {} fail.", path, e);
        }
    }

    public void processDirectory(Path path) {
        walk(path, this::process);
    }

    /**
     * Обрабатывает один файл. Блокировка не даёт сканированию библиотеки
     * и наблюдателю файловой системы обрабатывать файлы одновременно.
     *
     * @param file файл книги
     */
    public void process(Path file) {
        processLock.lock();
        try {
            processFile(file);
        } finally {
            processLock.unlock();
        }
    }

    private void processFile(Path file) {
        file = file.toAbsolutePath();
        if (isHidden(file)) {
            log.debug("Skip hidden file: {}", file);
            return;
        }
        log.info("Find file: {}", file);
        try {
            if (!processedFileService.isChanged(file)) {
                log.debug("Skip unchanged file: {}", file);
                return;
            }
            boolean archive = file.toString()
                    .toLowerCase()
                    .endsWith(".zip");
            if (archive) {
                processArchive(file);
            } else {
                register(file);
            }
            processedFileService.markProcessed(
                    file,
                    ProcessResult.SUCCESS,
                    null,
                    Files.size(file),
                    modifiedAt(file)
            );
        } catch (Exception e) {
            log.error("Process {} fail.", file, e);
            processedFileService.markProcessed(
                    file,
                    ProcessResult.ERROR,
                    StringUtils.abbreviate(String.valueOf(e.getMessage()), 4096),
                    null,
                    null
            );
        }
    }

    private void processArchive(Path archive) throws IOException {
        log.info("Scan archive.");
        try (var fs = FileSystems.newFileSystem(archive)) {
            if (fs == null) {
                throw new IOException("Unsupported archive: " + archive);
            }
            walk(fs.getPath("/"), file -> {
                if (isSupported(file)) {
                    register(file);
                }
            });
        }
        log.info("Scan archive complete.");
    }

    private static boolean isHidden(Path file) {
        Path name = file.getFileName();
        return name != null && name.toString()
                .startsWith(".");
    }

    private boolean isSupported(Path file) {
        String type = getType(file.getFileName());
        return StringUtils.isNotBlank(type) && renderFactory.supports(type);
    }

    /**
     * Обрабатывает добавленный файл и возвращает зарегистрированные по нему книги.
     * Для архива это все книги внутри него.
     *
     * @param file файл книги
     */
    public List<Book> processAndGet(Path file) throws IOException {
        Path absolute = file.toAbsolutePath();
        process(absolute);
        List<Book> books = bookService.findByUriContaining(
                absolute.toUri()
                        .toString()
        );
        if (books.isEmpty()) {
            throw new IOException("Не удалось зарегистрировать книгу: " + absolute);
        }
        return books;
    }

    private void register(Path file) throws IOException {
        Path name = file.getFileName();
        String type = getType(name);
        Info info = info(file, type);
        URI uri = file.toUri();
        UUID id = bookService.findByUri(uri)
                .map(Book::getId)
                .orElse(null);
        Book book = new Book(
                id,
                Objects.requireNonNullElse(info.getTitle(), name.toString()),
                Objects.requireNonNullElse(info.getAuthor(), "N/A"),
                null,
                info.getSequenceName(),
                info.getSequenceNumber(),
                type,
                uri,
                checksum(file),
                null,
                Files.size(file)
        );
        log.info("{} file ({}): {}", id == null ? "Register" : "Update", book.getChecksum(), file);
        bookService.save(book);
    }

    private String getType(Path filename) {
        return StringUtils.substringAfterLast(filename.toString(), ".")
                .toUpperCase();
    }

    private Info info(Path file, String type) throws IOException {
        return IOUtil.readFile(file, is -> {
            Render render = renderFactory.getRender(type);
            return render.info(is);
        });
    }

    private String checksum(Path file) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("MD5");
            return IOUtil.readFile(file, is -> {
                byte[] buffer = new byte[1024];
                int rb;
                while ((rb = is.read(buffer)) > 0) {
                    digest.update(buffer, 0, rb);
                }
                return HexFormat.of()
                        .formatHex(digest.digest());
            });
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException(e);
        }
    }

    private static Instant modifiedAt(Path file) throws IOException {
        return Files.getLastModifiedTime(file)
                .toInstant();
    }

    /**
     * Признак выполняющегося в данный момент сканирования каталога книг.
     */
    public boolean isScanning() {
        return scanning.get();
    }

    /**
     * Запускает полное сканирование каталога книг в фоновом потоке.
     *
     * @return {@code false}, если сканирование уже выполняется
     */
    public boolean scanAsync() {
        if (!scanning.compareAndSet(false, true)) {
            log.info("Scan books is already running.");
            return false;
        }
        try {
            scanExecutor.submit(this::scan);
        } catch (RuntimeException e) {
            scanning.set(false);
            throw e;
        }
        return true;
    }

    private void scan() {
        log.info("Start scan books...");
        try {
            walk(pathBooks, this::process);
            log.info("Stop all scan books.");
        } finally {
            scanning.set(false);
        }
    }

    @Override
    public void firstRun() {
        scanAsync();
    }
}
