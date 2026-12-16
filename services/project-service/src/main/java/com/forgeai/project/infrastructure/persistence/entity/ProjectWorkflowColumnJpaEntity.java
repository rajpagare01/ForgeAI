package com.forgeai.project.infrastructure.persistence.entity;

import com.forgeai.project.domain.model.TaskStatus;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "project_workflow_columns", uniqueConstraints = {
        @UniqueConstraint(name = "uq_project_workflow_status", columnNames = {"project_id", "status_key"})
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ProjectWorkflowColumnJpaEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "project_id", nullable = false)
    private UUID projectId;

    @Column(name = "workspace_id", nullable = false)
    private UUID workspaceId;

    @Column(name = "organization_id")
    private UUID organizationId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status_key", nullable = false, length = 32)
    private TaskStatus statusKey;

    @Column(name = "display_name", nullable = false, length = 64)
    private String displayName;

    @Column(name = "position", nullable = false)
    private int position;

    @Column(name = "wip_limit")
    private Integer wipLimit;

    @Column(name = "is_terminal", nullable = false)
    private boolean terminal;

    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    @Builder.Default
    private Instant updatedAt = Instant.now();
}
