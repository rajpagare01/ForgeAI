package com.forgeai.testing.application.command;

import com.forgeai.testing.domain.model.TestResultStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public record RecordManualResultsCommand(
        @Valid
        List<ManualResultEntry> results,
        Boolean completeRun,
        UUID testCaseId,
        TestResultStatus status,
        Long durationMs,
        String notes,
        String executedBy,
        List<Map<String, Object>> stepResults,
        String errorMessage
) {
    public record ManualResultEntry(
            @NotNull(message = "Test case ID is required")
            UUID testCaseId,

            @NotNull(message = "Status is required")
            TestResultStatus status,

            Long durationMs,
            String notes,
            String executedBy,
            List<Map<String, Object>> stepResults,
            String errorMessage
    ) {}
}
