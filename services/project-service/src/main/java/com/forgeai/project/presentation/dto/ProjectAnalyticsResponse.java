package com.forgeai.project.presentation.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ProjectAnalyticsResponse(
        UUID projectId,
        long totalTasks,
        long completedTasks,
        long overdueCount,
        Double averageCycleTimeHours,
        Double averageLeadTimeHours,
        UUID activeSprintId,
        String activeSprintName,
        List<SprintVelocityPoint> velocitySeries,
        List<BurndownPoint> burndownSeries,
        List<AssigneeWorkloadItem> workloadByAssignee,
        Instant generatedAt
) {
    public record SprintVelocityPoint(
            UUID sprintId,
            String sprintName,
            String status,
            int committedPoints,
            int completedPoints,
            int committedTasks,
            int completedTasks
    ) {}

    public record BurndownPoint(
            String date,
            double idealRemainingPoints,
            double actualRemainingPoints
    ) {}

    public record AssigneeWorkloadItem(
            UUID assigneeId,
            String assigneeName,
            int totalTasks,
            int todoTasks,
            int inProgressTasks,
            int doneTasks,
            int totalStoryPoints
    ) {}
}
