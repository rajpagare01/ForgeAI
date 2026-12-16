package com.forgeai.project.application.command;

import com.forgeai.project.domain.model.DependencyType;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record CreateTaskDependencyCommand(
        @NotNull(message = "Target task ID is required")
        UUID targetTaskId,
        @NotNull(message = "Dependency type is required")
        DependencyType dependencyType
) {
}
