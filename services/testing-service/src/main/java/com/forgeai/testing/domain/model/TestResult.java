package com.forgeai.testing.domain.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TestResult {
    private UUID id;
    private UUID organizationId;
    private UUID workspaceId;
    private String scope;
    private UUID testRunId;
    private UUID testCaseId;
    private String name;
    private String testCaseName;
    private String classname;
    private TestResultStatus status;
    private Long durationMs;
    private String errorMessage;
    private String stackTrace;
    private String notes;
    private String executedBy;
    private String stepResultsJson;
    @Builder.Default
    private Integer attemptNumber = 1;
    @Builder.Default
    private Boolean isFlaky = false;
    private String failureFingerprint;
    private Instant createdAt;
}
