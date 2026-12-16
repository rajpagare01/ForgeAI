package com.forgeai.testing.infrastructure.persistence.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "test_case_quarantine", indexes = {
        @Index(name = "idx_quarantine_ws_case", columnList = "workspace_id, test_case_id")
})
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TestCaseQuarantineJpaEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workspace_id", nullable = false)
    private UUID workspaceId;

    @Column(name = "organization_id")
    private UUID organizationId;

    @Column(name = "scope", nullable = false, length = 32)
    @Builder.Default
    private String scope = "ORGANIZATION";

    @Column(name = "test_case_id", nullable = false)
    private UUID testCaseId;

    @Column(name = "reason", columnDefinition = "TEXT")
    private String reason;

    @Column(name = "quarantined_by", length = 64)
    private String quarantinedBy;

    @Column(name = "quarantined_at", nullable = false)
    private Instant quarantinedAt;

    @Column(name = "expires_at")
    private Instant expiresAt;

    @Column(name = "active", nullable = false)
    @Builder.Default
    private Boolean active = true;

    @PrePersist
    public void prePersist() {
        if (quarantinedAt == null) quarantinedAt = Instant.now();
        if (active == null) active = true;
        if (scope == null) scope = organizationId != null ? "ORGANIZATION" : "PERSONAL";
    }
}
