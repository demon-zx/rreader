package ru.terentjev.service.model;

import java.util.List;
import java.util.UUID;

/**
 * Предварительная информация о загруженном во временную папку файле.
 *
 * @param id             идентификатор загрузки
 * @param fileName       исходное имя файла
 * @param type           определённый формат
 * @param title          название из метаданных
 * @param author         автор из метаданных
 * @param sequenceName   название серии
 * @param sequenceNumber номер в серии
 * @param size           размер файла в байтах
 * @param archive        является ли файл архивом
 * @param booksCount     количество книг в архиве
 * @param similar        похожие книги, уже имеющиеся в библиотеке
 */
public record UploadPreview(
        UUID id,
        String fileName,
        String type,
        String title,
        String author,
        String sequenceName,
        Integer sequenceNumber,
        long size,
        boolean archive,
        int booksCount,
        List<Book> similar
) {
}
