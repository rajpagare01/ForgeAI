package com.forgeai.project.application.command;

import com.forgeai.project.domain.model.TaskPriority;
import com.forgeai.project.domain.model.TaskStatus;
import jakarta.validation.constraints.NotEmpty;

import java.util.List;
import java.util.UUID;

public record BulkUpdateTasksCommand(
        @NotEmpty(message = "At least one taskId is required")
        List<UUID> taskIds,
        TaskStatus status,
        TaskPriority priority,
        UUID assigneeId,
        Boolean clearAssignee,
        UUID sprintId,
        Boolean clearSprint,
        List<UUID> labelIds,
        Boolean replaceLabels
) {
}
