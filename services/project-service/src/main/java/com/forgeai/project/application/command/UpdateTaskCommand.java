package com.forgeai.project.application.command;

import com.forgeai.project.domain.model.TaskPriority;
import com.forgeai.project.domain.model.TaskStatus;
import com.forgeai.project.domain.model.TaskType;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record UpdateTaskCommand(
        @Size(max = 500, message = "Title cannot exceed 500 characters")
        String title,
        String description,
        TaskPriority priority,
        TaskType taskType,
        TaskStatus status,
        Instant startDate,
        Instant dueDate,
        @Min(value = 0, message = "Story points cannot be negative")
        Integer storyPoints,
        @DecimalMin(value = "0.0", message = "Estimated hours cannot be negative")
        BigDecimal estimatedHours,
        @DecimalMin(value = "0.0", message = "Logged hours cannot be negative")
        BigDecimal loggedHours,
        UUID requirementId,
        UUID assigneeId,
        UUID sprintId,
        UUID milestoneId,
        UUID parentTaskId,
        List<UUID> labelIds,
        @Size(max = 64, message = "Board rank cannot exceed 64 characters")
        String boardRank,
        Integer version,
        Boolean clearStartDate,
        Boolean clearDueDate,
        Boolean clearStoryPoints,
        Boolean clearEstimatedHours,
        Boolean clearRequirement,
        Boolean clearAssignee,
        Boolean clearSprint,
        Boolean clearMilestone,
        Boolean clearParentTask
) {
}
