package com.forgeai.testing.presentation.controller;

import com.forgeai.testing.application.service.TestAnalyticsService;
import com.forgeai.testing.domain.model.TestRetentionPolicy;
import com.forgeai.testing.infrastructure.security.TenantContext;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/testing")
@RequiredArgsConstructor
public class TestAnalyticsController {

    private final TestAnalyticsService testAnalyticsService;

    public record RetentionPolicyRequest(Integer retainDays, Integer retainArtifactsDays) {}

    @GetMapping("/analytics/trends")
    public ResponseEntity<TestAnalyticsService.AnalyticsTrendsResponse> getTrends(
            @RequestParam(required = false) UUID repositoryId,
            @RequestParam(required = false, defaultValue = "30") Integer days) {
        return ResponseEntity.ok(testAnalyticsService.getTrends(
                TenantContext.getWorkspaceId(),
                TenantContext.getOrganizationId(),
                TenantContext.getWorkspaceScope(),
                repositoryId,
                days));
    }

    @GetMapping("/analytics/duration-regressions")
    public ResponseEntity<List<TestAnalyticsService.DurationRegressionEntry>> getDurationRegressions(
            @RequestParam(required = false) UUID repositoryId) {
        return ResponseEntity.ok(testAnalyticsService.detectDurationRegressions(
                TenantContext.getWorkspaceId(),
                TenantContext.getOrganizationId(),
                TenantContext.getWorkspaceScope(),
                repositoryId));
    }

    @GetMapping("/retention-policy")
    public ResponseEntity<TestRetentionPolicy> getRetentionPolicy() {
        return ResponseEntity.ok(testAnalyticsService.getRetentionPolicy(
                TenantContext.getWorkspaceId(),
                TenantContext.getOrganizationId(),
                TenantContext.getWorkspaceScope()));
    }

    @PutMapping("/retention-policy")
    public ResponseEntity<TestRetentionPolicy> updateRetentionPolicy(@RequestBody RetentionPolicyRequest request) {
        return ResponseEntity.ok(testAnalyticsService.updateRetentionPolicy(
                TenantContext.getWorkspaceId(),
                TenantContext.getOrganizationId(),
                TenantContext.getWorkspaceScope(),
                request != null ? request.retainDays() : 90,
                request != null ? request.retainArtifactsDays() : 30));
    }
}
