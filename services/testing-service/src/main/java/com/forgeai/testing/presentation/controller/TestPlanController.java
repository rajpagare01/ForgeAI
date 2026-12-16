package com.forgeai.testing.presentation.controller;

import com.forgeai.testing.application.command.CreateTestPlanCommand;
import com.forgeai.testing.application.command.LaunchTestPlanRunCommand;
import com.forgeai.testing.application.command.RecordManualResultsCommand;
import com.forgeai.testing.application.command.UpdateTestPlanCommand;
import com.forgeai.testing.application.service.TestPlanService;
import com.forgeai.testing.domain.model.TestPlan;
import com.forgeai.testing.domain.model.TestPlanStatus;
import com.forgeai.testing.domain.model.TestResult;
import com.forgeai.testing.domain.model.TestRun;
import com.forgeai.testing.infrastructure.security.TenantContext;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class TestPlanController {

    private final TestPlanService testPlanService;

    @PostMapping("/test-plans")
    public ResponseEntity<TestPlan> createPlan(@Valid @RequestBody CreateTestPlanCommand command) {
        TestPlan created = testPlanService.createPlan(
                TenantContext.getWorkspaceId(),
                TenantContext.getOrganizationId(),
                TenantContext.getWorkspaceScope(),
                command);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping("/test-plans")
    public ResponseEntity<List<TestPlan>> listPlans(
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) TestPlanStatus status) {
        return ResponseEntity.ok(testPlanService.listPlans(
                TenantContext.getWorkspaceId(),
                TenantContext.getOrganizationId(),
                TenantContext.getWorkspaceScope(),
                projectId,
                status));
    }

    @GetMapping("/test-plans/{planId}")
    public ResponseEntity<TestPlan> getPlan(@PathVariable UUID planId) {
        return ResponseEntity.ok(testPlanService.getPlan(
                TenantContext.getWorkspaceId(),
                TenantContext.getOrganizationId(),
                TenantContext.getWorkspaceScope(),
                planId));
    }

    @PatchMapping("/test-plans/{planId}")
    public ResponseEntity<TestPlan> updatePlan(
            @PathVariable UUID planId,
            @Valid @RequestBody UpdateTestPlanCommand command) {
        return ResponseEntity.ok(testPlanService.updatePlan(
                TenantContext.getWorkspaceId(),
                TenantContext.getOrganizationId(),
                TenantContext.getWorkspaceScope(),
                planId,
                command));
    }

    @DeleteMapping("/test-plans/{planId}")
    public ResponseEntity<Void> deletePlan(@PathVariable UUID planId) {
        testPlanService.deletePlan(
                TenantContext.getWorkspaceId(),
                TenantContext.getOrganizationId(),
                TenantContext.getWorkspaceScope(),
                planId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/test-plans/{planId}/runs")
    public ResponseEntity<TestRun> launchPlanRun(
            @PathVariable UUID planId,
            @RequestBody(required = false) LaunchTestPlanRunCommand command) {
        TestRun run = testPlanService.launchRunFromPlan(
                TenantContext.getWorkspaceId(),
                TenantContext.getOrganizationId(),
                TenantContext.getWorkspaceScope(),
                planId,
                command);
        return ResponseEntity.status(HttpStatus.CREATED).body(run);
    }

    @PostMapping("/test-runs/{runId}/manual-results")
    public ResponseEntity<List<TestResult>> recordManualResults(
            @PathVariable UUID runId,
            @Valid @RequestBody RecordManualResultsCommand command) {
        return ResponseEntity.ok(testPlanService.recordManualResults(
                TenantContext.getWorkspaceId(),
                TenantContext.getOrganizationId(),
                TenantContext.getWorkspaceScope(),
                runId,
                command));
    }
}
