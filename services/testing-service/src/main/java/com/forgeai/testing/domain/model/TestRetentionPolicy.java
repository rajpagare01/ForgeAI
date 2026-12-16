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
public class TestRetentionPolicy {
    private UUID id;
    private UUID workspaceId;
    private UUID organizationId;
    private String scope;
    @Builder.Default
    private Integer retainDays = 90;
    @Builder.Default
    private Integer retainArtifactsDays = 30;
    private Instant updatedAt;
}
