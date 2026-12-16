package com.forgeai.testing.presentation.controller;

import com.forgeai.testing.application.service.FlakyTestDetectionService;
import com.forgeai.testing.application.service.TestRunComparisonService;
import com.forgeai.testing.domain.model.TestCaseQuarantine;
import com.forgeai.testing.infrastructure.security.TenantContext;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class TestingDiagnosticsController {

    private final FlakyTestDetectionService flakyTestDetectionService;
    private final TestRunComparisonService testRunComparisonService;

    public record QuarantineRequest(String reason, Instant expiresAt) {}

    @GetMapping("/testing/flaky-tests")
    public ResponseEntity<List<FlakyTestDetectionService.FlakyTestSummary>> listFlakyTests(
            @RequestParam(required = false) UUID repositoryId,
            @RequestParam(required = false) Integer windowRuns,
            @RequestParam(defaultValue = "true") boolean includeQuarantined) {
        return ResponseEntity.ok(flakyTestDetectionService.listFlakyTests(
                TenantContext.getWorkspaceId(),
                TenantContext.getOrganizationId(),
                TenantContext.getWorkspaceScope(),
                repositoryId,
                windowRuns,
                includeQuarantined));
    }

    @PostMapping("/test-cases/{caseId}/quarantine")
    public ResponseEntity<TestCaseQuarantine> quarantineCase(
            @PathVariable UUID caseId,
            @RequestBody(required = false) QuarantineRequest request) {
        return ResponseEntity.ok(flakyTestDetectionService.quarantineTestCase(
                TenantContext.getWorkspaceId(),
                TenantContext.getOrganizationId(),
                TenantContext.getWorkspaceScope(),
                caseId,
                request != null ? request.reason() : null,
                request != null ? request.expiresAt() : null));
    }

    @DeleteMapping("/test-cases/{caseId}/quarantine")
    public ResponseEntity<Void> unquarantineCase(@PathVariable UUID caseId) {
        flakyTestDetectionService.unquarantineTestCase(
                TenantContext.getWorkspaceId(),
                TenantContext.getOrganizationId(),
                TenantContext.getWorkspaceScope(),
                caseId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/test-runs/{runId}/compare")
    public ResponseEntity<TestRunComparisonService.RunComparisonResponse> compareRuns(
            @PathVariable UUID runId,
            @RequestParam UUID baselineRunId) {
        return ResponseEntity.ok(testRunComparisonService.compareRuns(
                TenantContext.getWorkspaceId(),
                TenantContext.getOrganizationId(),
                TenantContext.getWorkspaceScope(),
                runId,
                baselineRunId));
    }
}
