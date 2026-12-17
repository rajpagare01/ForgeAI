package com.forgeai.sourcecontrol.infrastructure.persistence.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "repository_governance_rules")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RepositoryGovernanceRuleJpaEntity {

    @Id
    @Column(name = "repository_id", nullable = false)
    private UUID repositoryId;

    @Column(name = "workspace_id")
    private UUID workspaceId;

    @Column(name = "organization_id")
    private UUID organizationId;

    @Column(name = "codeowners_content", columnDefinition = "TEXT")
    private String codeownersContent;

    @Column(name = "branch_protection_json", columnDefinition = "TEXT")
    private String branchProtectionJson;

    @Column(name = "synced_at", nullable = false)
    private Instant syncedAt;

    @PrePersist
    @PreUpdate
    public void touch() {
        if (syncedAt == null) {
            syncedAt = Instant.now();
        }
    }
}
