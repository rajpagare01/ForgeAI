package com.forgeai.identity.infrastructure.security;

import com.forgeai.identity.domain.exception.InvalidCredentialsException;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.UUID;

public final class AuthPrincipalResolver {

    private AuthPrincipalResolver() {
    }

    public static UUID resolveUserId(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            throw new InvalidCredentialsException("Authenticated principal is required");
        }
        Object principal = authentication.getPrincipal();
        if (principal instanceof UUID uuid) {
            return uuid;
        }
        if (principal instanceof Jwt jwt && jwt.getSubject() != null) {
            return UUID.fromString(jwt.getSubject());
        }
        if (principal instanceof String s) {
            return UUID.fromString(s);
        }
        throw new InvalidCredentialsException("Unsupported authentication principal");
    }

    public static UUID resolveSessionId(Authentication authentication) {
        if (authentication != null && authentication.getPrincipal() instanceof Jwt jwt) {
            String sid = jwt.getClaimAsString("session_id");
            if (sid != null && !sid.isBlank()) {
                try {
                    return UUID.fromString(sid);
                } catch (IllegalArgumentException ignored) {
                }
            }
        }
        return null;
    }
}
