package com.forgeai.project.presentation.dto;

import com.forgeai.project.domain.model.Sprint;
import com.forgeai.project.domain.model.SprintStatus;

import java.time.Instant;
import java.util.UUID;

public record SprintResponse(
        UUID id,
        UUID projectId,
        UUID organizationId,
        String name,
        String goal,
        SprintStatus status,
        Instant startDate,
        Instant endDate,
        Instant completedAt,
        int totalTasks,
        int doneTasks,
        int totalStoryPoints,
        int completedStoryPoints,
        int rolledOverCount,
        Instant createdAt,
        Instant updatedAt
) {
    public static SprintResponse from(Sprint sprint) {
        return from(sprint, 0, 0, 0, 0, 0);
    }

    public static SprintResponse from(
            Sprint sprint,
            int totalTasks,
            int doneTasks,
            int totalStoryPoints,
            int completedStoryPoints,
            int rolledOverCount) {
        if (sprint == null) return null;
        return new SprintResponse(
                sprint.getId(),
                sprint.getProjectId(),
                sprint.getOrganizationId(),
                sprint.getName(),
                sprint.getGoal(),
                sprint.getStatus(),
                sprint.getStartDate(),
                sprint.getEndDate(),
                sprint.getCompletedAt(),
                totalTasks,
                doneTasks,
                totalStoryPoints,
                completedStoryPoints,
                rolledOverCount,
                sprint.getCreatedAt(),
                sprint.getUpdatedAt()
        );
    }
}
