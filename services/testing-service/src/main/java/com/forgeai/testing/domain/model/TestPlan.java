package com.forgeai.testing.domain.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TestPlan {
    private UUID id;
    private UUID workspaceId;
    private UUID organizationId;
    private String scope;
    private UUID projectId;
    private String name;
    private String description;
    private String targetRelease;
    private TestPlanStatus status;
    private String createdBy;
    private List<UUID> suiteIds;
    private Instant createdAt;
    private Instant updatedAt;
    private Instant deletedAt;
}
