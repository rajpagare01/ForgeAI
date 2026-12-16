package com.forgeai.project.application.command;

import com.forgeai.project.domain.model.TaskPriority;
import com.forgeai.project.domain.model.TaskType;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record CreateTaskCommand(
        UUID requirementId,

        @NotBlank(message = "Task key is required")
        @Size(max = 32, message = "Task key cannot exceed 32 characters")
        String taskKey,

        @NotBlank(message = "Title is required")
        @Size(max = 500, message = "Title cannot exceed 500 characters")
        String title,

        String description,

        TaskPriority priority,

        UUID assigneeId,

        TaskType taskType,
        Instant startDate,
        Instant dueDate,
        @Min(value = 0, message = "Story points cannot be negative")
        Integer storyPoints,
        @DecimalMin(value = "0.0", message = "Estimated hours cannot be negative")
        BigDecimal estimatedHours,
        @Size(max = 64, message = "Board rank cannot exceed 64 characters")
        String boardRank,
        List<UUID> labelIds,
        UUID sprintId,
        UUID milestoneId,
        UUID parentTaskId
) {
    public CreateTaskCommand(
            UUID requirementId,
            String taskKey,
            String title,
            String description,
            TaskPriority priority,
            UUID assigneeId
    ) {
        this(requirementId, taskKey, title, description, priority, assigneeId,
                null, null, null, null, null, null, null, null, null, null);
    }

    public CreateTaskCommand(
            UUID requirementId,
            String taskKey,
            String title,
            String description,
            TaskPriority priority,
            UUID assigneeId,
            TaskType taskType,
            Instant startDate,
            Instant dueDate,
            Integer storyPoints,
            BigDecimal estimatedHours,
            String boardRank,
            List<UUID> labelIds
    ) {
        this(requirementId, taskKey, title, description, priority, assigneeId,
                taskType, startDate, dueDate, storyPoints, estimatedHours, boardRank, labelIds, null, null, null);
    }
}
