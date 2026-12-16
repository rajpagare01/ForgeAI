package com.forgeai.project.application.command;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public record CreateSprintCommand(
        @NotBlank(message = "Sprint name is required")
        @Size(max = 255, message = "Sprint name cannot exceed 255 characters")
        String name,
        String goal,
        Instant startDate,
        Instant endDate
) {
}
