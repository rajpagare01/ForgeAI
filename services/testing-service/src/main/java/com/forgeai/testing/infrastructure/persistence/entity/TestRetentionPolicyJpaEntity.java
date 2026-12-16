package com.forgeai.testing.infrastructure.persistence.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "test_retention_policies", uniqueConstraints = {
        @UniqueConstraint(name = "uq_test_retention_policies_ws", columnNames = {"workspace_id"})
})
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TestRetentionPolicyJpaEntity {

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

    @Column(name = "retain_days", nullable = false)
    @Builder.Default
    private Integer retainDays = 90;

    @Column(name = "retain_artifacts_days", nullable = false)
    @Builder.Default
    private Integer retainArtifactsDays = 30;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist
    @PreUpdate
    public void touch() {
        updatedAt = Instant.now();
        if (retainDays == null) retainDays = 90;
        if (retainArtifactsDays == null) retainArtifactsDays = 30;
        if (scope == null) scope = organizationId != null ? "ORGANIZATION" : "PERSONAL";
    }
}
