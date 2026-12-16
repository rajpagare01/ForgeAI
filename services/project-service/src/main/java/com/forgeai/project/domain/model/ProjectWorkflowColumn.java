package com.forgeai.project.domain.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProjectWorkflowColumn {
    private UUID id;
    private UUID projectId;
    private UUID workspaceId;
    private UUID organizationId;
    private TaskStatus statusKey;
    private String displayName;
    private int position;
    private Integer wipLimit;
    private boolean terminal;
    private Instant createdAt;
    private Instant updatedAt;
}
