package com.forgeai.testing.domain.model;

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
public class TestResultArtifact {
    private UUID id;
    private UUID workspaceId;
    private UUID organizationId;
    private String scope;
    private UUID testRunId;
    private UUID testResultId;
    private ArtifactType artifactType;
    private String fileName;
    private String contentType;
    private Long sizeBytes;
    private String storageKey;
    private Instant createdAt;
}
