package com.forgeai.identity.application.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.forgeai.identity.application.port.out.PasswordHasher;
import com.forgeai.identity.application.port.out.UserRepository;
import com.forgeai.identity.domain.exception.InvalidCredentialsException;
import com.forgeai.identity.domain.exception.ResourceNotFoundException;
import com.forgeai.identity.domain.model.User;
import com.forgeai.identity.infrastructure.adapter.out.persistence.entity.UserMfaSettingsJpaEntity;
import com.forgeai.identity.infrastructure.adapter.out.persistence.repository.UserMfaSettingsRepository;
import com.forgeai.identity.infrastructure.security.IamCryptoUtil;
import com.forgeai.identity.infrastructure.security.TokenEncryptor;
import com.forgeai.identity.infrastructure.security.TotpUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

@Slf4j
@Service
public class MfaService {

    private static final int RECOVERY_CODE_COUNT = 8;
    private static final long CHALLENGE_TTL_SECONDS = 300L;

    private final UserMfaSettingsRepository mfaRepository;
    private final UserRepository userRepository;
    private final TokenEncryptor tokenEncryptor;
    private final PasswordHasher passwordHasher;
    private final SecurityEventService securityEventService;
    private final ObjectMapper objectMapper;
    private final String challengeSecret;

    @Autowired
    public MfaService(
            UserMfaSettingsRepository mfaRepository,
            UserRepository userRepository,
            TokenEncryptor tokenEncryptor,
            PasswordHasher passwordHasher,
            SecurityEventService securityEventService,
            ObjectMapper objectMapper,
            @Value("${forgeai.security.internal-secret:forgeai-dev-internal-secret}") String internalSecret) {
        this.mfaRepository = mfaRepository;
        this.userRepository = userRepository;
        this.tokenEncryptor = tokenEncryptor;
        this.passwordHasher = passwordHasher;
        this.securityEventService = securityEventService;
        this.objectMapper = objectMapper;
        this.challengeSecret = "mfa-challenge:" + (internalSecret != null && !internalSecret.isBlank()
                ? internalSecret
                : "forgeai-dev-internal-secret");
    }

    public record MfaSetupResult(String secret, String otpauthUri, List<String> recoveryCodes, boolean enabled) {}

    public record MfaStatusResult(boolean enabled, Instant enabledAt, int recoveryCodesRemaining) {}

    @Transactional(readOnly = true)
    public boolean isMfaEnabled(UUID userId) {
        if (userId == null) {
            return false;
        }
        return mfaRepository.findById(userId)
                .map(UserMfaSettingsJpaEntity::isEnabled)
                .orElse(false);
    }

    @Transactional(readOnly = true)
    public MfaStatusResult getStatus(UUID userId) {
        return mfaRepository.findById(userId)
                .map(entity -> new MfaStatusResult(
                        entity.isEnabled(),
                        entity.getEnabledAt(),
                        readHashes(entity.getRecoveryCodesHashesJson()).size()))
                .orElse(new MfaStatusResult(false, null, 0));
    }

    @Transactional
    public MfaSetupResult setup(UUID userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        var existingOpt = mfaRepository.findById(userId);
        if (existingOpt.isPresent() && existingOpt.get().isEnabled()) {
            throw new IllegalStateException("MFA is already enabled. Disable it first to reconfigure.");
        }

        String base32Secret = TotpUtil.generateBase32Secret();
        List<String> rawRecoveryCodes = new ArrayList<>(RECOVERY_CODE_COUNT);
        List<String> hashedRecoveryCodes = new ArrayList<>(RECOVERY_CODE_COUNT);
        for (int i = 0; i < RECOVERY_CODE_COUNT; i++) {
            String part1 = IamCryptoUtil.generateRandomUrlSafeToken(3).toUpperCase(Locale.ROOT).replace("-", "A").replace("_", "B");
            String part2 = IamCryptoUtil.generateRandomUrlSafeToken(3).toUpperCase(Locale.ROOT).replace("-", "C").replace("_", "D");
            String rawCode = (part1.substring(0, 4) + "-" + part2.substring(0, 4));
            rawRecoveryCodes.add(rawCode);
            hashedRecoveryCodes.add(IamCryptoUtil.sha256Hex(normalizeRecoveryCode(rawCode)));
        }

        UserMfaSettingsJpaEntity entity = existingOpt.orElseGet(UserMfaSettingsJpaEntity::new);
        entity.setUserId(userId);
        entity.setTotpSecretEncrypted(tokenEncryptor.encrypt(base32Secret));
        entity.setEnabled(false);
        entity.setEnabledAt(null);
        entity.setRecoveryCodesHashesJson(writeHashes(hashedRecoveryCodes));
        entity.setUpdatedAt(Instant.now());
        mfaRepository.save(entity);

        String label = user.getEmail() != null ? user.getEmail().value() : user.getUsername().value();
        String uri = TotpUtil.buildOtpAuthUri("ForgeAI", label, base32Secret);

        securityEventService.recordEvent(userId, null, "MFA_SETUP_INITIATED", null, null, "{}");
        return new MfaSetupResult(base32Secret, uri, rawRecoveryCodes, false);
    }

    @Transactional
    public MfaStatusResult verifyAndEnable(UUID userId, String code) {
        UserMfaSettingsJpaEntity entity = mfaRepository.findById(userId)
                .orElseThrow(() -> new IllegalStateException("MFA setup has not been initiated"));

        String secret = tokenEncryptor.decrypt(entity.getTotpSecretEncrypted());
        if (!TotpUtil.verifyCode(secret, code, Instant.now())) {
            throw new InvalidCredentialsException("Invalid verification code");
        }

        Instant now = Instant.now();
        entity.setEnabled(true);
        if (entity.getEnabledAt() == null) {
            entity.setEnabledAt(now);
        }
        entity.setUpdatedAt(now);
        mfaRepository.save(entity);

        securityEventService.recordEvent(userId, null, "MFA_ENABLED", null, null, "{}");
        return new MfaStatusResult(true, entity.getEnabledAt(), readHashes(entity.getRecoveryCodesHashesJson()).size());
    }

    @Transactional
    public void disable(UUID userId, String currentPassword, String code) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        if (!passwordHasher.matches(currentPassword, user.getPasswordHash())) {
            throw new InvalidCredentialsException("Current password is incorrect");
        }

        UserMfaSettingsJpaEntity entity = mfaRepository.findById(userId)
                .filter(UserMfaSettingsJpaEntity::isEnabled)
                .orElseThrow(() -> new IllegalStateException("MFA is not enabled"));

        if (!verifyCodeOrConsumeRecovery(entity, code)) {
            throw new InvalidCredentialsException("Invalid MFA code or recovery code");
        }

        mfaRepository.delete(entity);
        securityEventService.recordEvent(userId, null, "MFA_DISABLED", null, null, "{}");
    }

    public String createChallengeToken(UUID userId) {
        long exp = Instant.now().plus(CHALLENGE_TTL_SECONDS, ChronoUnit.SECONDS).getEpochSecond();
        String payload = "v1|" + userId + "|" + exp + "|" + IamCryptoUtil.generateRandomUrlSafeToken(12);
        return IamCryptoUtil.signChallengeToken(challengeSecret, payload);
    }

    @Transactional
    public UUID verifyChallengeAndConsumeCode(String challengeToken, String code) {
        String payload = IamCryptoUtil.verifyChallengeToken(challengeSecret, challengeToken);
        if (payload == null) {
            throw new InvalidCredentialsException("Invalid or expired MFA challenge");
        }
        String[] parts = payload.split("\\|");
        if (parts.length != 4 || !"v1".equals(parts[0])) {
            throw new InvalidCredentialsException("Invalid MFA challenge");
        }
        UUID userId;
        long exp;
        try {
            userId = UUID.fromString(parts[1]);
            exp = Long.parseLong(parts[2]);
        } catch (Exception e) {
            throw new InvalidCredentialsException("Invalid MFA challenge");
        }
        if (Instant.now().getEpochSecond() > exp) {
            throw new InvalidCredentialsException("MFA challenge expired");
        }

        UserMfaSettingsJpaEntity entity = mfaRepository.findById(userId)
                .filter(UserMfaSettingsJpaEntity::isEnabled)
                .orElseThrow(() -> new InvalidCredentialsException("MFA is not enabled for account"));

        if (!verifyCodeOrConsumeRecovery(entity, code)) {
            securityEventService.recordEvent(userId, null, "MFA_CHALLENGE_FAILED", null, null, "{}");
            throw new InvalidCredentialsException("Invalid MFA verification code");
        }
        mfaRepository.save(entity);
        return userId;
    }

    @Transactional
    public boolean verifyUserMfaCode(UUID userId, String code) {
        if (userId == null) {
            return false;
        }
        Optional<UserMfaSettingsJpaEntity> entityOpt = mfaRepository.findById(userId)
                .filter(UserMfaSettingsJpaEntity::isEnabled);
        if (entityOpt.isEmpty()) {
            return true;
        }
        UserMfaSettingsJpaEntity entity = entityOpt.get();
        if (!verifyCodeOrConsumeRecovery(entity, code)) {
            return false;
        }
        mfaRepository.save(entity);
        return true;
    }

    private boolean verifyCodeOrConsumeRecovery(UserMfaSettingsJpaEntity entity, String rawInput) {
        if (rawInput == null || rawInput.isBlank()) {
            return false;
        }
        String secret = tokenEncryptor.decrypt(entity.getTotpSecretEncrypted());
        if (TotpUtil.verifyCode(secret, rawInput, Instant.now())) {
            return true;
        }
        String normalizedHash = IamCryptoUtil.sha256Hex(normalizeRecoveryCode(rawInput));
        List<String> hashes = new ArrayList<>(readHashes(entity.getRecoveryCodesHashesJson()));
        for (int i = 0; i < hashes.size(); i++) {
            if (IamCryptoUtil.constantTimeEquals(hashes.get(i), normalizedHash)) {
                hashes.remove(i);
                entity.setRecoveryCodesHashesJson(writeHashes(hashes));
                entity.setUpdatedAt(Instant.now());
                return true;
            }
        }
        return false;
    }

    private String normalizeRecoveryCode(String input) {
        return input.trim().replace("-", "").replace(" ", "").toUpperCase(Locale.ROOT);
    }

    private List<String> readHashes(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception e) {
            return List.of();
        }
    }

    private String writeHashes(List<String> hashes) {
        try {
            return objectMapper.writeValueAsString(hashes);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize recovery codes", e);
        }
    }
}
