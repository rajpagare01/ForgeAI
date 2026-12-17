package com.forgeai.identity.application.service;

import com.forgeai.identity.application.port.out.PasswordHasher;
import com.forgeai.identity.application.port.out.RefreshTokenRepository;
import com.forgeai.identity.application.port.out.UserRepository;
import com.forgeai.identity.domain.event.PasswordResetRequestedEvent;
import com.forgeai.identity.domain.exception.InvalidCredentialsException;
import com.forgeai.identity.domain.exception.InvalidUserStateException;
import com.forgeai.identity.domain.model.Session;
import com.forgeai.identity.domain.model.User;
import com.forgeai.identity.domain.model.UserStatus;
import com.forgeai.identity.domain.valueobject.Email;
import com.forgeai.identity.domain.valueobject.RawPassword;
import com.forgeai.identity.infrastructure.adapter.out.persistence.entity.PasswordResetTokenJpaEntity;
import com.forgeai.identity.infrastructure.adapter.out.persistence.repository.PasswordResetTokenRepository;
import com.forgeai.identity.infrastructure.outbox.OutboxService;
import com.forgeai.identity.infrastructure.security.IamCryptoUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class PasswordResetService {

    private static final long TOKEN_TTL_MINUTES = 30L;

    private final UserRepository userRepository;
    private final PasswordResetTokenRepository passwordResetTokenRepository;
    private final PasswordHasher passwordHasher;
    private final SessionService sessionService;
    private final RefreshTokenRepository refreshTokenRepository;
    private final SecurityEventService securityEventService;
    private final OutboxService outboxService;

    @Transactional
    public void requestPasswordReset(String rawEmail) {
        if (rawEmail == null || rawEmail.isBlank()) {
            return;
        }
        Email emailObj;
        try {
            emailObj = new Email(rawEmail.trim());
        } catch (IllegalArgumentException ex) {
            // Do not leak validation/existence details on public forgot-password endpoint
            return;
        }

        userRepository.findByEmail(emailObj).ifPresent(user -> {
            if (user.getStatus() != UserStatus.ACTIVE) {
                return;
            }
            Instant now = Instant.now();
            Instant expiresAt = now.plus(TOKEN_TTL_MINUTES, ChronoUnit.MINUTES);
            String rawToken = IamCryptoUtil.generateRandomUrlSafeToken(32);
            String tokenHash = IamCryptoUtil.sha256Hex(rawToken);

            PasswordResetTokenJpaEntity tokenEntity = new PasswordResetTokenJpaEntity();
            tokenEntity.setUserId(user.getId());
            tokenEntity.setTokenHash(tokenHash);
            tokenEntity.setExpiresAt(expiresAt);
            tokenEntity.setCreatedAt(now);
            passwordResetTokenRepository.save(tokenEntity);

            outboxService.publish(PasswordResetRequestedEvent.builder()
                    .userId(user.getId())
                    .email(user.getEmail().value())
                    .resetToken(rawToken)
                    .expiresAt(expiresAt)
                    .timestamp(now)
                    .build(), MDC.get("traceId"));

            securityEventService.recordEvent(
                    user.getId(), null, "PASSWORD_RESET_REQUESTED", null, null, "{}");
        });
    }

    @Transactional
    public void resetPassword(String rawToken, String newPassword) {
        if (rawToken == null || rawToken.isBlank()) {
            throw new InvalidCredentialsException("Invalid or expired password reset token");
        }
        String tokenHash = IamCryptoUtil.sha256Hex(rawToken.trim());
        PasswordResetTokenJpaEntity tokenEntity = passwordResetTokenRepository.findByTokenHash(tokenHash)
                .orElseThrow(() -> new InvalidCredentialsException("Invalid or expired password reset token"));

        Instant now = Instant.now();
        if (tokenEntity.getUsedAt() != null || !tokenEntity.getExpiresAt().isAfter(now)) {
            throw new InvalidCredentialsException("Invalid or expired password reset token");
        }

        User user = userRepository.findById(tokenEntity.getUserId())
                .orElseThrow(() -> new InvalidCredentialsException("Invalid or expired password reset token"));

        if (user.getStatus() != UserStatus.ACTIVE) {
            throw new InvalidUserStateException("User account is not active");
        }

        RawPassword validated = new RawPassword(newPassword);
        user.setPasswordHash(passwordHasher.hash(validated.value()));
        user.setPasswordChangedAt(now);
        user.setFailedLoginCount(0);
        user.setLockedUntil(null);
        user.setUpdatedAt(now);
        userRepository.save(user);

        tokenEntity.setUsedAt(now);
        passwordResetTokenRepository.save(tokenEntity);

        List<Session> activeSessions = sessionService.getUserSessions(user.getId());
        for (Session s : activeSessions) {
            refreshTokenRepository.revokeBySessionId(s.getId());
        }
        sessionService.revokeAllUserSessions(user.getId());

        securityEventService.recordEvent(
                user.getId(), null, "PASSWORD_RESET_COMPLETED", null, null, "{}");
    }
}
