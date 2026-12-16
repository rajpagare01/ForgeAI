package com.forgeai.project.application.command;

import com.forgeai.project.domain.model.MilestoneStatus;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public record UpdateMilestoneCommand(
        @Size(max = 255, message = "Milestone title cannot exceed 255 characters")
        String title,
        String description,
        Instant targetDate,
        MilestoneStatus status,
        Boolean clearTargetDate
) {
}
