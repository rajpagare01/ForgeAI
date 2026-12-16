package com.forgeai.testing.application.command;

import com.forgeai.testing.domain.model.TestStep;

import java.util.List;

public record UpdateTestCaseCommand(
        String name,
        String classname,
        String requirementKey,
        String description,
        List<String> tags,
        String priority,
        String executionType,
        List<TestStep> steps,
        String expectedResult,
        Integer version
) {}
