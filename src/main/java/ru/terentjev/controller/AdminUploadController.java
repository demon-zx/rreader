package ru.terentjev.controller;

import io.micrometer.core.annotation.Timed;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import ru.terentjev.controller.mapper.ApiBookMapper;
import ru.terentjev.controller.model.ApiBook;
import ru.terentjev.controller.model.ApiUploadPreview;
import ru.terentjev.controller.model.ApiUploadResult;
import ru.terentjev.controller.model.ApiUploadCommitRequest;
import ru.terentjev.exception.InvalidArgumentException;
import ru.terentjev.security.SecurityUtil;
import ru.terentjev.service.BookWebUploadService;
import ru.terentjev.service.model.UploadPreview;
import ru.terentjev.service.model.UploadResult;

import java.io.InputStream;
import java.util.List;
import java.util.UUID;

@Timed
@RestController
@RequestMapping("admin/upload")
public class AdminUploadController extends AbstractController {
    private static final Logger log = LoggerFactory.getLogger(AdminUploadController.class);
    private final BookWebUploadService uploadService;

    public AdminUploadController(BookWebUploadService uploadService) {
        super(log);
        this.uploadService = uploadService;
    }

    /**
     * Сохраняет файл во временную папку, определяет формат, метаданные
     * и подбирает похожие книги в библиотеке.
     */
    @PostMapping
    public ApiUploadPreview upload(@RequestParam("file") MultipartFile file) {
        return run(
                () -> {
                    if (file == null || file.isEmpty()) {
                        throw new InvalidArgumentException("Файл не выбран");
                    }
                    log.info(
                            "Book upload requested by {}: {}.",
                            SecurityUtil.userRequired(),
                            file.getOriginalFilename()
                    );
                    try (InputStream content = file.getInputStream()) {
                        return uploadService.upload(file.getOriginalFilename(), content);
                    }
                },
                this::preview
        );
    }

    /**
     * Существующие подпапки библиотеки для подсказки при добавлении.
     */
    @GetMapping("folders")
    public List<String> folders() {
        return run(uploadService::folders, folders -> folders);
    }

    /**
     * Добавляет загруженный файл в библиотеку, при необходимости — в указанную подпапку.
     */
    @PostMapping("commit")
    public ApiUploadResult commit(@RequestBody ApiUploadCommitRequest request) {
        return run(
                () -> {
                    if (request == null || request.id() == null) {
                        throw new InvalidArgumentException("Не указан идентификатор загрузки");
                    }
                    log.info(
                            "Book upload {} commit to folder '{}' requested by {}.",
                            request.id(),
                            request.folder(),
                            SecurityUtil.userRequired()
                    );
                    return uploadService.commit(request.id(), request.folder());
                },
                this::result
        );
    }

    /**
     * Отменяет загрузку и удаляет временный файл.
     */
    @DeleteMapping("{id}")
    public boolean cancel(@PathVariable UUID id) {
        return run(() -> uploadService.cancel(id), canceled -> canceled);
    }

    private ApiUploadPreview preview(UploadPreview preview) {
        return new ApiUploadPreview(
                preview.id(),
                preview.fileName(),
                preview.type(),
                preview.title(),
                preview.author(),
                preview.sequenceName(),
                preview.sequenceNumber(),
                preview.size(),
                preview.archive(),
                preview.booksCount(),
                preview.similar()
                        .stream()
                        .map(ApiBookMapper.mapper::from)
                        .toList()
        );
    }

    private ApiUploadResult result(UploadResult result) {
        List<ApiBook> books = result.books()
                .stream()
                .map(ApiBookMapper.mapper::from)
                .toList();
        return new ApiUploadResult(result.folder(), books);
    }
}
