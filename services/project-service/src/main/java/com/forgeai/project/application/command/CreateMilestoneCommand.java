package com.forgeai.project.application.command;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public record CreateMilestoneCommand(
        @NotBlank(message = "Milestone title is required")
        @Size(max = 255, message = "Milestone title cannot exceed 255 characters")
        String title,
        String description,
        Instant targetDate
) {
}
