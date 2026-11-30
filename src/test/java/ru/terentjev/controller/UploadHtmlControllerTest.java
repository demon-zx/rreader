package ru.terentjev.controller;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.ui.Model;

import ru.terentjev.security.SecurityConfig;
import ru.terentjev.service.render.RenderFactory;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Тестирует страницу загрузки книги: доступ и форматы, полученные от сервера.
 */
class UploadHtmlControllerTest {
    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("Формирует accept из поддерживаемых сервером форматов")
    void uploadBuildsAcceptFromSupportedFormats() {
        RenderFactory renderFactory = mock(RenderFactory.class);
        when(renderFactory.types()).thenReturn(List.of("FB2", "PDF"));
        authenticateAsAdmin();
        UploadHtmlController controller = new UploadHtmlController(renderFactory);
        Model model = new ExtendedModelMap();
        // act
        String view = controller.upload(model);
        // assert
        assertEquals("upload", view);
        assertEquals(List.of("FB2", "PDF", "ZIP"), model.getAttribute("formats"));
        assertEquals(".fb2,.pdf,.zip", model.getAttribute("formatsAccept"));
    }

    @Test
    @DisplayName("Перенаправляет не администратора в библиотеку")
    void uploadRedirectsNonAdmin() {
        RenderFactory renderFactory = mock(RenderFactory.class);
        UploadHtmlController controller = new UploadHtmlController(renderFactory);
        Model model = new ExtendedModelMap();
        // act
        String view = controller.upload(model);
        // assert
        assertEquals("redirect:/", view);
    }

    private static void authenticateAsAdmin() {
        SecurityContextHolder.getContext()
                .setAuthentication(
                        new UsernamePasswordAuthenticationToken(
                                "admin",
                                "n/a",
                                List.of(new SimpleGrantedAuthority("ROLE_" + SecurityConfig.ROLE_ADMINISTRATOR))
                        )
                );
    }
}
