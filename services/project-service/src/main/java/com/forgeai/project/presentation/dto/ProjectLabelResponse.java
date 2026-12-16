package com.forgeai.project.presentation.dto;

import com.forgeai.project.domain.model.ProjectLabel;

import java.time.Instant;
import java.util.UUID;

public record ProjectLabelResponse(
        UUID id,
        UUID projectId,
        String name,
        String color,
        Instant createdAt
) {
    public static ProjectLabelResponse from(ProjectLabel label) {
        if (label == null) return null;
        return new ProjectLabelResponse(
                label.getId(),
                label.getProjectId(),
                label.getName(),
                label.getColor(),
                label.getCreatedAt()
        );
    }
}
