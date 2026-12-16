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
public class TaskActivityLog {
    private UUID id;
    private UUID taskId;
    private UUID projectId;
    private UUID workspaceId;
    private UUID organizationId;
    private UUID actorId;
    private String action;
    private String fieldName;
    private String oldValue;
    private String newValue;
    private Instant createdAt;
}
