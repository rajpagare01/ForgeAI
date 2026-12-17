package com.forgeai.identity.api.controller;

import com.forgeai.identity.application.port.out.RefreshTokenRepository;
import com.forgeai.identity.application.service.SecurityEventService;
import com.forgeai.identity.application.service.SessionService;
import com.forgeai.identity.domain.exception.AccessDeniedException;
import com.forgeai.identity.domain.exception.ResourceNotFoundException;
import com.forgeai.identity.domain.model.Session;
import com.forgeai.identity.infrastructure.security.AuthPrincipalResolver;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/users/me/sessions")
@RequiredArgsConstructor
public class UserSessionController {

    private final SessionService sessionService;
    private final RefreshTokenRepository refreshTokenRepository;
    private final SecurityEventService securityEventService;

    public record SessionView(
            UUID id,
            String deviceInfo,
            String ipAddress,
            Instant createdAt,
            Instant lastActiveAt,
            Instant expiresAt,
            boolean current
    ) {}

    @GetMapping
    public ResponseEntity<List<SessionView>> listActiveSessions(Authentication authentication) {
        UUID userId = AuthPrincipalResolver.resolveUserId(authentication);
        UUID currentSessionId = AuthPrincipalResolver.resolveSessionId(authentication);
        List<SessionView> views = sessionService.getUserSessions(userId).stream()
                .map(s -> new SessionView(
                        s.getId(),
                        s.getDeviceInfo(),
                        s.getIpAddress(),
                        s.getCreatedAt(),
                        s.getLastActiveAt() != null ? s.getLastActiveAt() : s.getLastUsedAt(),
                        s.getExpiresAt(),
                        currentSessionId != null && currentSessionId.equals(s.getId())
                ))
                .toList();
        return ResponseEntity.ok(views);
    }

    @DeleteMapping("/{sessionId}")
    @Transactional
    public ResponseEntity<Void> revokeSession(
            Authentication authentication,
            @PathVariable UUID sessionId) {
        UUID userId = AuthPrincipalResolver.resolveUserId(authentication);
        Session session = sessionService.getSession(sessionId);
        if (session == null || session.getRevokedAt() != null) {
            throw new ResourceNotFoundException("Session not found");
        }
        if (!userId.equals(session.getUserId())) {
            throw new AccessDeniedException("Cannot revoke another user's session");
        }
        sessionService.revokeSession(sessionId);
        refreshTokenRepository.revokeBySessionId(sessionId);
        securityEventService.recordEvent(
                userId, null, "SESSION_REVOKED_BY_USER", null, null,
                "{\"sessionId\":\"" + sessionId + "\"}");
        return ResponseEntity.noContent().build();
    }
}
