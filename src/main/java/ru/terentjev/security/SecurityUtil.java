package ru.terentjev.security;

import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Collection;
import java.util.Optional;

public final class SecurityUtil {
    private SecurityUtil() {
    }

    /**
     * Возвращает имя текущего аутентифицированного пользователя.
     */
    public static Optional<String> user() {
        return Optional.ofNullable(SecurityContextHolder.getContext())
                .map(SecurityContext::getAuthentication)
                .filter(Authentication::isAuthenticated)
                .map(Authentication::getName);
    }

    public static String userRequired() {
        return user().orElseThrow(() -> new BadCredentialsException("User not found"));
    }

    /**
     * Проверяет, есть ли у текущего пользователя указанная роль.
     *
     * @param role имя роли без префикса {@code ROLE_}
     */
    public static boolean hasRole(String role) {
        return Optional.ofNullable(SecurityContextHolder.getContext())
                .map(SecurityContext::getAuthentication)
                .filter(Authentication::isAuthenticated)
                .map(Authentication::getAuthorities)
                .stream()
                .flatMap(Collection::stream)
                .map(GrantedAuthority::getAuthority)
                .anyMatch(("ROLE_" + role)::equals);
    }
}
