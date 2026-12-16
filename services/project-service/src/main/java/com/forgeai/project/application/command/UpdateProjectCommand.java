package com.forgeai.project.application.command;

import com.forgeai.project.domain.model.ProjectStatus;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public record UpdateProjectCommand(
        @Size(max = 255, message = "Project name cannot exceed 255 characters")
        String name,
        String description,
        ProjectStatus status,
        UUID teamId,
        Boolean clearTeam
) {
}
