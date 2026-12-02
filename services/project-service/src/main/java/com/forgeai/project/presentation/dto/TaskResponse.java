package com.forgeai.project.presentation.dto;

import com.forgeai.project.domain.model.Task;
import com.forgeai.project.domain.model.TaskPriority;
import com.forgeai.project.domain.model.TaskStatus;

import java.time.Instant;
import java.util.UUID;

public record TaskResponse(
        UUID id,
        UUID projectId,
        UUID organizationId,
        UUID requirementId,
        String requirementKey,
        String taskKey,
        String title,
        String description,
        TaskStatus status,
        TaskPriority priority,
        UUID assigneeId,
        String assigneeName,
        String assigneeRole,
        UUID reporterId,
        Integer linkedPrNumber,
        String branchName,
        Integer version,
        Instant createdAt,
        Instant updatedAt
) {
    public static TaskResponse from(Task task) {
        return from(task, null, null, null, null, null);
    }

    public static TaskResponse from(Task task, String requirementKey, Integer linkedPrNumber, String branchName) {
        return from(task, requirementKey, linkedPrNumber, branchName, null, null);
    }

    public static TaskResponse from(
            Task task,
            String requirementKey,
            Integer linkedPrNumber,
            String branchName,
            String assigneeName,
            String assigneeRole) {
        if (task == null) return null;
        return new TaskResponse(
                task.getId(),
                task.getProjectId(),
                task.getOrganizationId(),
                task.getRequirementId(),
                requirementKey,
                task.getTaskKey(),
                task.getTitle(),
                task.getDescription(),
                task.getStatus(),
                task.getPriority(),
                task.getAssigneeId(),
                assigneeName,
                assigneeRole,
                task.getReporterId(),
                linkedPrNumber,
                branchName,
                task.getVersion(),
                task.getCreatedAt(),
                task.getUpdatedAt()
        );
    }
}
