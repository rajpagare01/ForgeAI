package com.forgeai.testing.application.dto;

import com.forgeai.testing.domain.model.TestResult;

import java.util.List;

public record TestResultPage(
        List<TestResult> items,
        long totalCount,
        int page,
        int size,
        int totalPages
) {}
