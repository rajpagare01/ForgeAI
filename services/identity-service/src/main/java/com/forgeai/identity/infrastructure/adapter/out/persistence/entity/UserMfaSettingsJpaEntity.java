package com.forgeai.identity.infrastructure.adapter.out.persistence.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "user_mfa_settings")
@Getter
@Setter
public class UserMfaSettingsJpaEntity {

    @Id
    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "totp_secret_encrypted", nullable = false, columnDefinition = "TEXT")
    private String totpSecretEncrypted;

    @Column(name = "enabled", nullable = false)
    private boolean enabled;

    @Column(name = "recovery_codes_hashes_json", nullable = false, columnDefinition = "TEXT")
    private String recoveryCodesHashesJson = "[]";

    @Column(name = "enabled_at")
    private Instant enabledAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist
    @PreUpdate
    public void touch() {
        updatedAt = Instant.now();
    }
}
