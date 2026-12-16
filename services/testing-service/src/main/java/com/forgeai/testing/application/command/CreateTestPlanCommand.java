package com.forgeai.testing.application.command;

import com.forgeai.testing.domain.model.TestPlanStatus;
import jakarta.validation.constraints.NotBlank;

import java.util.List;
import java.util.UUID;

public record CreateTestPlanCommand(
        UUID projectId,

        @NotBlank(message = "Test plan name is required")
        String name,

        String description,
        String targetRelease,
        TestPlanStatus status,
        List<UUID> suiteIds
) {}
