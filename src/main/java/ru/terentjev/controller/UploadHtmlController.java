package ru.terentjev.controller;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

import ru.terentjev.security.SecurityConfig;
import ru.terentjev.security.SecurityUtil;
import ru.terentjev.service.BookWebUploadService;
import ru.terentjev.service.render.RenderFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

@Controller
@RequestMapping("upload")
public class UploadHtmlController extends AbstractController {
    private static final Logger log = LoggerFactory.getLogger(UploadHtmlController.class);
    private final RenderFactory renderFactory;

    public UploadHtmlController(RenderFactory renderFactory) {
        super(log);
        this.renderFactory = renderFactory;
    }

    @GetMapping
    public String upload(Model model) {
        if (!SecurityUtil.hasRole(SecurityConfig.ROLE_ADMINISTRATOR)) {
            return "redirect:/";
        }
        List<String> formats = new ArrayList<>(renderFactory.types());
        formats.add(BookWebUploadService.ARCHIVE_TYPE);
        formats.sort(String.CASE_INSENSITIVE_ORDER);
        model.addAttribute("formats", formats);
        model.addAttribute("formatsAccept", accept(formats));
        return "upload";
    }

    /**
     * Формирует значение атрибута {@code accept} для поля выбора файла.
     *
     * @param formats поддерживаемые форматы без точки
     * @return список расширений через запятую, например {@code .fb2,.pdf,.zip}
     */
    private static String accept(List<String> formats) {
        return formats.stream()
                .map(format -> "." + format.toLowerCase(Locale.ROOT))
                .collect(Collectors.joining(","));
    }
}
