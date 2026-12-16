package com.forgeai.project.presentation.dto;

import com.forgeai.project.domain.model.Task;
import com.forgeai.project.domain.model.TaskPriority;
import com.forgeai.project.domain.model.TaskStatus;
import com.forgeai.project.domain.model.TaskType;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record TaskResponse(
        UUID id,
        UUID projectId,
        UUID organizationId,
        UUID requirementId,
        String requirementKey,
        UUID sprintId,
        UUID milestoneId,
        UUID parentTaskId,
        Integer subtaskTotal,
        Integer subtaskDone,
        String taskKey,
        String title,
        String description,
        TaskStatus status,
        TaskPriority priority,
        TaskType taskType,
        Instant startDate,
        Instant dueDate,
        Integer storyPoints,
        BigDecimal estimatedHours,
        BigDecimal loggedHours,
        String boardRank,
        List<ProjectLabelResponse> labels,
        UUID assigneeId,
        String assigneeName,
        String assigneeRole,
        UUID reporterId,
        Integer linkedPrNumber,
        String branchName,
        String wipWarning,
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
        return from(task, requirementKey, linkedPrNumber, branchName, assigneeName, assigneeRole, null);
    }

    public static TaskResponse from(
            Task task,
            String requirementKey,
            Integer linkedPrNumber,
            String branchName,
            String assigneeName,
            String assigneeRole,
            String wipWarning) {
        return from(task, requirementKey, linkedPrNumber, branchName, assigneeName, assigneeRole, wipWarning, 0, 0);
    }

    public static TaskResponse from(
            Task task,
            String requirementKey,
            Integer linkedPrNumber,
            String branchName,
            String assigneeName,
            String assigneeRole,
            String wipWarning,
            Integer subtaskTotal,
            Integer subtaskDone) {
        if (task == null) return null;
        List<ProjectLabelResponse> labelResponses = task.getLabels() == null
                ? List.of()
                : task.getLabels().stream().map(ProjectLabelResponse::from).toList();
        return new TaskResponse(
                task.getId(),
                task.getProjectId(),
                task.getOrganizationId(),
                task.getRequirementId(),
                requirementKey,
                task.getSprintId(),
                task.getMilestoneId(),
                task.getParentTaskId(),
                subtaskTotal != null ? subtaskTotal : 0,
                subtaskDone != null ? subtaskDone : 0,
                task.getTaskKey(),
                task.getTitle(),
                task.getDescription(),
                task.getStatus(),
                task.getPriority(),
                task.getTaskType() != null ? task.getTaskType() : TaskType.TASK,
                task.getStartDate(),
                task.getDueDate(),
                task.getStoryPoints(),
                task.getEstimatedHours(),
                task.getLoggedHours() != null ? task.getLoggedHours() : BigDecimal.ZERO,
                task.getBoardRank() != null ? task.getBoardRank() : "m",
                labelResponses,
                task.getAssigneeId(),
                assigneeName,
                assigneeRole,
                task.getReporterId(),
                linkedPrNumber,
                branchName,
                wipWarning,
                task.getVersion(),
                task.getCreatedAt(),
                task.getUpdatedAt()
        );
    }
}
