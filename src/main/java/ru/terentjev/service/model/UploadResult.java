package ru.terentjev.service.model;

import java.util.List;

/**
 * Результат добавления загруженного файла в библиотеку.
 *
 * @param folder подпапка библиотеки, в которую добавлен файл
 * @param books  зарегистрированные книги
 */
public record UploadResult(String folder, List<Book> books) {
}
