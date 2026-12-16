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
public class TaskAttachment {
    private UUID id;
    private UUID taskId;
    private UUID projectId;
    private UUID workspaceId;
    private UUID organizationId;
    private UUID uploadedBy;
    private String fileName;
    private String contentType;
    private Long sizeBytes;
    private String storageKey;
    private Instant createdAt;
}
