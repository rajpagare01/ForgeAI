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
public class TaskComment {
    private UUID id;
    private UUID taskId;
    private UUID projectId;
    private UUID workspaceId;
    private UUID organizationId;
    private UUID authorId;
    private String body;
    private String mentionsJson;
    private Instant createdAt;
    private Instant updatedAt;
    private Instant deletedAt;
}
