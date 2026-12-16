package com.forgeai.project.presentation.dto;

import com.forgeai.project.domain.model.Milestone;
import com.forgeai.project.domain.model.MilestoneStatus;

import java.time.Instant;
import java.util.UUID;

public record MilestoneResponse(
        UUID id,
        UUID projectId,
        UUID organizationId,
        String title,
        String description,
        Instant targetDate,
        MilestoneStatus status,
        Instant createdAt,
        Instant updatedAt
) {
    public static MilestoneResponse from(Milestone milestone) {
        if (milestone == null) return null;
        return new MilestoneResponse(
                milestone.getId(),
                milestone.getProjectId(),
                milestone.getOrganizationId(),
                milestone.getTitle(),
                milestone.getDescription(),
                milestone.getTargetDate(),
                milestone.getStatus(),
                milestone.getCreatedAt(),
                milestone.getUpdatedAt()
        );
    }
}
