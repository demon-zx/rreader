package ru.terentjev.controller;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import ru.terentjev.service.BookUploadService;

import java.util.Collections;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AdminLibraryController.class)
@AutoConfigureMockMvc(addFilters = false)
@Import(AdminLibraryControllerTest.TestConfig.class)
class AdminLibraryControllerTest {
    static class TestConfig {
        @Bean
        SimpleMeterRegistry meterRegistry() {
            return new SimpleMeterRegistry();
        }
    }

    @Autowired
    private MockMvc mockMvc;
    @MockitoBean
    private BookUploadService bookUploadService;

    @Test
    void scanStartsLibraryScan() throws Exception {
        when(bookUploadService.scanAsync()).thenReturn(true);
        mockMvc.perform(
                post("/api/v1/admin/library/scan")
                        .with(authenticatedUser("admin"))
        )
                .andExpect(status().isOk())
                .andExpect(content().string("true"));
        verify(bookUploadService).scanAsync();
    }

    @Test
    void scanReturnsFalseWhenAlreadyRunning() throws Exception {
        when(bookUploadService.scanAsync()).thenReturn(false);
        mockMvc.perform(
                post("/api/v1/admin/library/scan")
                        .with(authenticatedUser("admin"))
        )
                .andExpect(status().isOk())
                .andExpect(content().string("false"));
    }

    @Test
    void scanReturns500WhenServiceFails() throws Exception {
        when(bookUploadService.scanAsync()).thenThrow(new IllegalStateException("boom"));
        mockMvc.perform(
                post("/api/v1/admin/library/scan")
                        .with(authenticatedUser("admin"))
        )
                .andExpect(status().isInternalServerError());
    }

    @Test
    void statusReturnsScanningFlag() throws Exception {
        when(bookUploadService.isScanning()).thenReturn(true);
        mockMvc.perform(
                get("/api/v1/admin/library/scan")
                        .with(authenticatedUser("admin"))
        )
                .andExpect(status().isOk())
                .andExpect(content().string("true"));
    }

    @Test
    void statusReturns500WhenServiceFails() throws Exception {
        when(bookUploadService.isScanning()).thenThrow(new IllegalStateException("boom"));
        mockMvc.perform(
                get("/api/v1/admin/library/scan")
                        .with(authenticatedUser("admin"))
        )
                .andExpect(status().isInternalServerError());
    }

    private static RequestPostProcessor authenticatedUser(String username) {
        return request -> {
            SecurityContextHolder.getContext()
                    .setAuthentication(
                            new UsernamePasswordAuthenticationToken(
                                    username,
                                    null,
                                    Collections.emptyList()
                            )
                    );
            return request;
        };
    }
}
