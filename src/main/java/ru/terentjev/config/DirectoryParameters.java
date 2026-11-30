package ru.terentjev.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Каталоги приложения. Все пути приводятся к абсолютному нормализованному виду,
 * а временная папка по умолчанию размещается как подпапка стандартного каталога
 * временных файлов JVM.
 */
@ConfigurationProperties(prefix = "application.path")
public record DirectoryParameters(Path config, Path books, Path pages, Path temp) {
    private static final Logger log = LoggerFactory.getLogger(DirectoryParameters.class);
    private static final String TEMP_DIRECTORY = "rreader";

    public DirectoryParameters {
        if (temp == null) {
            temp = defaultTemp();
        }
        config = absolute(config);
        books = absolute(books);
        pages = absolute(pages);
        temp = absolute(temp);
        try {
            checkAndCreate(config);
            checkAndCreate(books);
            checkAndCreate(pages);
            checkAndCreate(temp);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Временная папка приложения в стандартном каталоге временных файлов JVM.
     */
    private static Path defaultTemp() {
        return Path.of(System.getProperty("java.io.tmpdir"), TEMP_DIRECTORY);
    }

    /**
     * Приводит путь к абсолютному нормализованному виду.
     */
    private static Path absolute(Path path) {
        return path.toAbsolutePath()
                .normalize();
    }

    private void checkAndCreate(Path path) throws IOException {
        log.info("Check directory: {}", path);
        if (Files.notExists(path)) {
            log.info("Create directory: {}", path);
            Files.createDirectories(path);
        }
    }
}
