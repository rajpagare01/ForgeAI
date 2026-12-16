package com.forgeai.project.application.command;

import com.forgeai.project.domain.model.RequirementStatus;
import jakarta.validation.constraints.Size;

public record UpdateRequirementCommand(
        @Size(max = 500, message = "Title cannot exceed 500 characters")
        String title,
        String description,
        RequirementStatus status,
        Integer version
) {
}
