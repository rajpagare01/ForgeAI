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
public class Sprint {
    private UUID id;
    private UUID projectId;
    private UUID workspaceId;
    private UUID organizationId;
    private String name;
    private String goal;
    @Builder.Default
    private SprintStatus status = SprintStatus.PLANNED;
    private Instant startDate;
    private Instant endDate;
    private Instant completedAt;
    private Instant createdAt;
    private Instant updatedAt;
}
