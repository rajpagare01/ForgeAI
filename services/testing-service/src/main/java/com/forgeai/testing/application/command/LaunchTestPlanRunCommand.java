package com.forgeai.testing.application.command;

import java.util.UUID;

public record LaunchTestPlanRunCommand(
        UUID repositoryId,
        String commitSha,
        String executionMode,
        String headBranch
) {}
