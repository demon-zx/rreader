package ru.terentjev.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.junit.jupiter.MockitoExtension;

import ru.terentjev.config.DirectoryParameters;
import ru.terentjev.exception.InvalidArgumentException;
import ru.terentjev.service.model.Book;
import ru.terentjev.service.model.UploadPreview;
import ru.terentjev.service.model.UploadResult;
import ru.terentjev.service.render.Info;
import ru.terentjev.service.render.OpenInfo;
import ru.terentjev.service.render.Render;
import ru.terentjev.service.render.RenderFactory;
import ru.terentjev.service.render.RenderSettings;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BookWebUploadServiceTest {
    @TempDir
    Path tempDir;
    private BookService bookService;
    private BookUploadService bookUploadService;
    private BookWebUploadService service;
    private DirectoryParameters directories;

    @BeforeEach
    void setUp() {
        bookService = mock(BookService.class);
        bookUploadService = mock(BookUploadService.class);
        directories = new DirectoryParameters(
                tempDir.resolve("config"),
                tempDir.resolve("books"),
                tempDir.resolve("pages"),
                tempDir.resolve("temp")
        );
        RenderFactory renderFactory = new RenderFactory(List.of(new StubRender()));
        service = new BookWebUploadService(
                directories,
                renderFactory,
                bookService,
                bookUploadService,
                Clock.systemUTC()
        );
    }

    @Test
    @DisplayName("Определяет формат и читает метаданные при загрузке")
    void uploadDetectsFormatAndReadsMetadata() throws Exception {
        when(bookService.findSimilar("Title", "Author", 10)).thenReturn(List.of());
        // act
        UploadPreview preview = service.upload("book.fb2", stream("content"));
        // assert
        assertEquals("FB2", preview.type());
        assertEquals("Title", preview.title());
        assertEquals("Author", preview.author());
        assertEquals("Series", preview.sequenceName());
        assertEquals(2, preview.sequenceNumber());
        assertEquals(7, preview.size());
        assertFalse(preview.archive());
        assertEquals(1, tempFiles());
    }

    @Test
    @DisplayName("Добавляет книгу в указанную подпапку")
    void commitMovesFileIntoSubfolder() throws Exception {
        when(bookService.findSimilar(anyString(), nullable(String.class), anyInt())).thenReturn(List.of());
        when(bookUploadService.processAndGet(any(Path.class))).thenAnswer(invocation -> {
            Path file = invocation.getArgument(0);
            return List.of(book(file));
        });
        UploadPreview preview = service.upload("book.fb2", stream("content"));
        // act
        UploadResult result = service.commit(preview.id(), "sub/dir");
        // assert
        assertEquals("sub/dir", result.folder());
        assertEquals(
                1,
                result.books()
                        .size()
        );
        Path target = directories.books()
                .resolve("sub/dir/book.fb2");
        assertTrue(Files.exists(target));
        assertEquals("content", Files.readString(target));
        assertEquals(0, tempFiles());
    }

    @Test
    @DisplayName("Не перезаписывает существующий файл при добавлении")
    void commitDoesNotOverwriteExistingFile() throws Exception {
        when(bookService.findSimilar(anyString(), nullable(String.class), anyInt())).thenReturn(List.of());
        when(bookUploadService.processAndGet(any(Path.class))).thenAnswer(invocation -> {
            Path file = invocation.getArgument(0);
            return List.of(book(file));
        });
        Path existing = directories.books()
                .resolve("book.fb2");
        Files.createDirectories(existing.getParent());
        Files.writeString(existing, "old");
        UploadPreview preview = service.upload("book.fb2", stream("new"));
        // act
        service.commit(preview.id(), null);
        // assert
        assertEquals("old", Files.readString(existing));
        assertEquals(
                "new",
                Files.readString(
                        directories.books()
                                .resolve("book (1).fb2")
                )
        );
    }

    @Test
    @DisplayName("Запрещает подпапку за пределами библиотеки")
    void commitRejectsFolderOutsideLibrary() throws Exception {
        when(bookService.findSimilar(anyString(), nullable(String.class), anyInt())).thenReturn(List.of());
        UploadPreview preview = service.upload("book.fb2", stream("content"));
        // act
        InvalidArgumentException error = assertThrows(
                InvalidArgumentException.class,
                () -> service.commit(preview.id(), "../outside")
        );
        // assert
        assertTrue(
                error.getMessage()
                        .contains("Некорректное имя подпапки")
        );
        assertFalse(Files.exists(tempDir.resolve("outside")));
        assertTrue(service.cancel(preview.id()));
        assertEquals(0, tempFiles());
    }

    @Test
    @DisplayName("Отменяет загрузку и удаляет временный файл")
    void cancelDeletesTemporaryFile() throws Exception {
        when(bookService.findSimilar(anyString(), nullable(String.class), anyInt())).thenReturn(List.of());
        UploadPreview preview = service.upload("book.fb2", stream("content"));
        // act
        boolean canceled = service.cancel(preview.id());
        // assert
        assertTrue(canceled);
        assertEquals(0, tempFiles());
        assertFalse(
                service.cancel(preview.id())
        );
    }

    @Test
    @DisplayName("Отклоняет файл неподдерживаемого формата")
    void unsupportedFormatIsRejected() {
        // act
        InvalidArgumentException error = assertThrows(
                InvalidArgumentException.class,
                () -> service.upload("book.exe", stream("content"))
        );
        // assert
        assertTrue(
                error.getMessage()
                        .contains("Неподдерживаемый формат")
        );
    }

    @Test
    @DisplayName("Читает метаданные первой книги из архива")
    void archivePreviewReadsFirstBook() throws Exception {
        when(bookService.findSimilar(anyString(), nullable(String.class), anyInt())).thenReturn(List.of());
        // act
        UploadPreview preview = service.upload("books.zip", stream(zip()));
        // assert
        assertTrue(preview.archive());
        assertEquals("ZIP", preview.type());
        assertEquals(1, preview.booksCount());
        assertEquals("Title", preview.title());
    }

    @Test
    @DisplayName("Возвращает относительные пути существующих подпапок")
    void foldersReturnsRelativeDirectories() throws Exception {
        Files.createDirectories(
                directories.books()
                        .resolve("a/b")
        );
        Files.createDirectories(
                directories.books()
                        .resolve(".hidden")
        );
        // act
        List<String> folders = service.folders();
        // assert
        assertEquals(
                List.of("a", "a/b"),
                folders
        );
    }

    private long tempFiles() throws IOException {
        if (Files.notExists(directories.temp())) {
            return 0;
        }
        try (Stream<Path> files = Files.list(directories.temp())) {
            return files.count();
        }
    }

    private static InputStream stream(String content) {
        return new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8));
    }

    private static InputStream stream(byte[] content) {
        return new ByteArrayInputStream(content);
    }

    private static byte[] zip() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry("1.fb2"));
            zip.write("content".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        return out.toByteArray();
    }

    private static Book book(Path file) {
        return new Book(
                UUID.randomUUID(),
                "Title",
                "Author",
                null,
                "Series",
                2,
                "FB2",
                file.toUri(),
                "checksum",
                null,
                100
        );
    }

    private static class StubRender implements Render {
        @Override
        public String type() {
            return "FB2";
        }

        @Override
        public List<String> settingsDefinitions() {
            return List.of();
        }

        @Override
        public Info info(InputStream is) {
            return new Info("Author", "Title", "Series", 2);
        }

        @Override
        public OpenInfo open(
                RenderSettings settings,
                InputStream is,
                Path bookDirectory,
                Path deviceDirectory
        ) {
            return null;
        }

        @Override
        public void cover(InputStream is, Path bookDirectory, OutputStream os) {
        }

        @Override
        public void render(
                RenderSettings settings,
                int page,
                InputStream is,
                Path bookDirectory,
                Path deviceDirectory,
                OutputStream os
        ) {
        }
    }
}
