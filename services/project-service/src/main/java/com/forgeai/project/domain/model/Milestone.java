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
public class Milestone {
    private UUID id;
    private UUID projectId;
    private UUID workspaceId;
    private UUID organizationId;
    private String title;
    private String description;
    private Instant targetDate;
    @Builder.Default
    private MilestoneStatus status = MilestoneStatus.OPEN;
    private Instant createdAt;
    private Instant updatedAt;
}
