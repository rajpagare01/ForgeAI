package com.forgeai.project.infrastructure.persistence.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "deployments")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DeploymentJpaEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workspace_id", nullable = false)
    private UUID workspaceId;

    @Column(name = "organization_id")
    private UUID organizationId;

    @Column(name = "project_id", nullable = false)
    private UUID projectId;

    @Column(name = "repository_id")
    private UUID repositoryId;

    @Column(name = "environment", nullable = false, length = 24)
    private String environment;

    @Column(name = "version_tag", nullable = false, length = 120)
    private String versionTag;

    @Column(name = "commit_sha", length = 64)
    private String commitSha;

    @Column(name = "status", nullable = false, length = 24)
    @Builder.Default
    private String status = "PENDING";

    @Column(name = "started_at", nullable = false)
    private Instant startedAt;

    @Column(name = "finished_at")
    private Instant finishedAt;

    @Column(name = "deployed_by")
    private UUID deployedBy;

    @Column(name = "traceability_snapshot_id")
    private UUID traceabilitySnapshotId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    public void prePersist() {
        Instant now = Instant.now();
        if (startedAt == null) startedAt = now;
        if (createdAt == null) createdAt = now;
        if (status == null) status = "PENDING";
    }
}
