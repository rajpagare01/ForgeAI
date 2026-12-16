package com.forgeai.testing.application.command;

import com.forgeai.testing.domain.model.TestPlanStatus;

import java.util.List;
import java.util.UUID;

public record UpdateTestPlanCommand(
        UUID projectId,
        String name,
        String description,
        String targetRelease,
        TestPlanStatus status,
        List<UUID> suiteIds
) {}
