package com.forgeai.testing.application.command;

import java.util.List;

public record UpdateTestSuiteCommand(
        String name,
        String framework,
        String description,
        List<String> tags,
        String priority,
        String executionType,
        Integer version
) {}
