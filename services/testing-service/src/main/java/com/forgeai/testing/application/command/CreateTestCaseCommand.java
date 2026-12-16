package com.forgeai.testing.application.command;

import com.forgeai.testing.domain.model.TestStep;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.List;
import java.util.UUID;

public record CreateTestCaseCommand(
        @NotNull(message = "Suite ID is required")
        UUID suiteId,

        @NotBlank(message = "Test case name is required")
        String name,

        String classname,
        String requirementKey,
        String description,
        List<String> tags,
        String priority,
        String executionType,
        List<TestStep> steps,
        String expectedResult
) {}
