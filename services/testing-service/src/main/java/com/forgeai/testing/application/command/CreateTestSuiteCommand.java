package com.forgeai.testing.application.command;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.List;
import java.util.UUID;

public record CreateTestSuiteCommand(
        @NotNull(message = "Repository ID is required")
        UUID repositoryId,

        @NotBlank(message = "Suite name is required")
        String name,

        String framework,
        String description,
        List<String> tags,
        String priority,
        String executionType
) {}
