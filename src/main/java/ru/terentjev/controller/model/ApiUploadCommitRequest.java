package ru.terentjev.controller.model;

import java.util.UUID;

/**
 * Запрос на добавление загруженного файла в библиотеку.
 *
 * @param id     идентификатор загрузки
 * @param folder подпапка библиотеки
 */
public record ApiUploadCommitRequest(UUID id, String folder) {
}
