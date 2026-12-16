package com.forgeai.project.application.command;

import com.forgeai.project.domain.model.TaskStatus;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public record ReorderTaskCommand(
        TaskStatus status,
        @Size(max = 64, message = "Board rank cannot exceed 64 characters")
        String boardRank,
        UUID previousTaskId,
        UUID nextTaskId,
        Integer version
) {
}
