package com.forgeai.testing.presentation.controller;

import com.forgeai.testing.application.command.CreateTestCaseCommand;
import com.forgeai.testing.application.command.CreateTestSuiteCommand;
import com.forgeai.testing.application.command.UpdateTestCaseCommand;
import com.forgeai.testing.application.command.UpdateTestSuiteCommand;
import com.forgeai.testing.application.service.TestAuthoringService;
import com.forgeai.testing.domain.model.TestCase;
import com.forgeai.testing.domain.model.TestSuite;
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
public class TestAuthoringController {

    private final TestAuthoringService testAuthoringService;

    @PostMapping("/test-suites")
    public ResponseEntity<TestSuite> createSuite(@Valid @RequestBody CreateTestSuiteCommand command) {
        TestSuite created = testAuthoringService.createSuite(
                TenantContext.getWorkspaceId(),
                TenantContext.getOrganizationId(),
                TenantContext.getWorkspaceScope(),
                command);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping("/test-suites")
    public ResponseEntity<List<TestSuite>> listSuites(
            @RequestParam(required = false) UUID repositoryId,
            @RequestParam(required = false) String executionType,
            @RequestParam(required = false) String q) {
        return ResponseEntity.ok(testAuthoringService.listSuites(
                TenantContext.getWorkspaceId(),
                TenantContext.getOrganizationId(),
                TenantContext.getWorkspaceScope(),
                repositoryId,
                executionType,
                q));
    }

    @GetMapping("/test-suites/{suiteId}")
    public ResponseEntity<TestSuite> getSuite(@PathVariable UUID suiteId) {
        return ResponseEntity.ok(testAuthoringService.getSuite(
                TenantContext.getWorkspaceId(),
                TenantContext.getOrganizationId(),
                TenantContext.getWorkspaceScope(),
                suiteId));
    }

    @PatchMapping("/test-suites/{suiteId}")
    public ResponseEntity<TestSuite> updateSuite(
            @PathVariable UUID suiteId,
            @Valid @RequestBody UpdateTestSuiteCommand command) {
        return ResponseEntity.ok(testAuthoringService.updateSuite(
                TenantContext.getWorkspaceId(),
                TenantContext.getOrganizationId(),
                TenantContext.getWorkspaceScope(),
                suiteId,
                command));
    }

    @DeleteMapping("/test-suites/{suiteId}")
    public ResponseEntity<Void> deleteSuite(@PathVariable UUID suiteId) {
        testAuthoringService.deleteSuite(
                TenantContext.getWorkspaceId(),
                TenantContext.getOrganizationId(),
                TenantContext.getWorkspaceScope(),
                suiteId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/test-cases")
    public ResponseEntity<TestCase> createCase(@Valid @RequestBody CreateTestCaseCommand command) {
        TestCase created = testAuthoringService.createCase(
                TenantContext.getWorkspaceId(),
                TenantContext.getOrganizationId(),
                TenantContext.getWorkspaceScope(),
                command);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping("/test-cases")
    public ResponseEntity<List<TestCase>> listCases(
            @RequestParam(required = false) UUID suiteId,
            @RequestParam(required = false) String requirementKey,
            @RequestParam(required = false) String priority,
            @RequestParam(required = false) String executionType,
            @RequestParam(required = false) String q) {
        return ResponseEntity.ok(testAuthoringService.listCases(
                TenantContext.getWorkspaceId(),
                TenantContext.getOrganizationId(),
                TenantContext.getWorkspaceScope(),
                suiteId,
                requirementKey,
                priority,
                executionType,
                q));
    }

    @GetMapping("/test-cases/{caseId}")
    public ResponseEntity<TestCase> getCase(@PathVariable UUID caseId) {
        return ResponseEntity.ok(testAuthoringService.getCase(
                TenantContext.getWorkspaceId(),
                TenantContext.getOrganizationId(),
                TenantContext.getWorkspaceScope(),
                caseId));
    }

    @PatchMapping("/test-cases/{caseId}")
    public ResponseEntity<TestCase> updateCase(
            @PathVariable UUID caseId,
            @Valid @RequestBody UpdateTestCaseCommand command) {
        return ResponseEntity.ok(testAuthoringService.updateCase(
                TenantContext.getWorkspaceId(),
                TenantContext.getOrganizationId(),
                TenantContext.getWorkspaceScope(),
                caseId,
                command));
    }

    @DeleteMapping("/test-cases/{caseId}")
    public ResponseEntity<Void> deleteCase(@PathVariable UUID caseId) {
        testAuthoringService.deleteCase(
                TenantContext.getWorkspaceId(),
                TenantContext.getOrganizationId(),
                TenantContext.getWorkspaceScope(),
                caseId);
        return ResponseEntity.noContent().build();
    }
}
