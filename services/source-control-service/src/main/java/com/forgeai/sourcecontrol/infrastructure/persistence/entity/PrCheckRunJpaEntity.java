package com.forgeai.sourcecontrol.infrastructure.persistence.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "pr_check_runs", indexes = {
        @Index(name = "idx_pcr_repo_pr", columnList = "repository_id, pull_request_number")
})
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PrCheckRunJpaEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workspace_id")
    private UUID workspaceId;

    @Column(name = "organization_id")
    private UUID organizationId;

    @Column(name = "repository_id", nullable = false)
    private UUID repositoryId;

    @Column(name = "pull_request_number", nullable = false)
    private Integer pullRequestNumber;

    @Column(name = "head_sha", nullable = false, length = 64)
    private String headSha;

    @Column(name = "external_check_id", length = 128)
    private String externalCheckId;

    @Column(name = "status", nullable = false, length = 32)
    @Builder.Default
    private String status = "COMPLETED";

    @Column(name = "conclusion", length = 32)
    private String conclusion;

    @Column(name = "summary", columnDefinition = "TEXT")
    private String summary;

    @Column(name = "annotations_json", nullable = false, columnDefinition = "TEXT")
    @Builder.Default
    private String annotationsJson = "[]";

    @Column(name = "synced_at", nullable = false)
    private Instant syncedAt;

    @PrePersist
    public void prePersist() {
        if (syncedAt == null) {
            syncedAt = Instant.now();
        }
        if (annotationsJson == null) {
            annotationsJson = "[]";
        }
    }
}
