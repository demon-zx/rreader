package ru.terentjev.controller;

import io.micrometer.core.annotation.Timed;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import ru.terentjev.security.SecurityUtil;
import ru.terentjev.service.BookUploadService;

@Timed
@RestController
@RequestMapping("admin/library")
public class AdminLibraryController extends AbstractController {
    private static final Logger log = LoggerFactory.getLogger(AdminLibraryController.class);
    private final BookUploadService bookUploadService;

    public AdminLibraryController(BookUploadService bookUploadService) {
        super(log);
        this.bookUploadService = bookUploadService;
    }

    /**
     * Запускает сканирование каталога книг в фоновом потоке.
     *
     * @return {@code false}, если сканирование уже выполняется
     */
    @PostMapping("scan")
    public boolean scan() {
        return run(
                () -> {
                    log.info("Library scan requested by {}.", SecurityUtil.userRequired());
                    return bookUploadService.scanAsync();
                },
                b -> b
        );
    }

    /**
     * Текущее состояние сканирования каталога книг.
     */
    @GetMapping("scan")
    public boolean scanning() {
        return run(bookUploadService::isScanning, b -> b);
    }
}
