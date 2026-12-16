package com.forgeai.testing.application.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.forgeai.testing.application.command.CreateTestPlanCommand;
import com.forgeai.testing.application.command.LaunchTestPlanRunCommand;
import com.forgeai.testing.application.command.RecordManualResultsCommand;
import com.forgeai.testing.application.command.UpdateTestPlanCommand;
import com.forgeai.testing.domain.exception.ResourceNotFoundException;
import com.forgeai.testing.domain.model.*;
import com.forgeai.testing.domain.repository.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class TestPlanService {

    private static final String DEFAULT_MANUAL_COMMIT_SHA = "0000000000000000000000000000000000000000";

    private final TestPlanRepository testPlanRepository;
    private final TestSuiteRepository testSuiteRepository;
    private final TestCaseRepository testCaseRepository;
    private final TestRunRepository testRunRepository;
    private final TestResultRepository testResultRepository;
    private final TestRunApplicationService testRunApplicationService;
    private final TenantScopeHelper tenantScopeHelper;
    private final AuditService auditService;
    private final ObjectMapper objectMapper;

    @Transactional
    public TestPlan createPlan(UUID workspaceId, UUID organizationId, String scope, CreateTestPlanCommand command) {
        TenantScopeHelper.TenantScope tenant = tenantScopeHelper.resolve(workspaceId, organizationId, scope);
        List<UUID> validSuiteIds = resolveOwnedSuiteIds(tenant.effectiveWorkspaceId(), command.suiteIds());

        Instant now = Instant.now();
        TestPlan plan = TestPlan.builder()
                .workspaceId(tenant.effectiveWorkspaceId())
                .organizationId(tenant.organizationId())
                .scope(tenant.scope())
                .projectId(command.projectId())
                .name(command.name().trim())
                .description(command.description())
                .targetRelease(command.targetRelease())
                .status(command.status() != null ? command.status() : TestPlanStatus.DRAFT)
                .createdBy(tenant.actorUserId())
                .suiteIds(validSuiteIds)
                .createdAt(now)
                .updatedAt(now)
                .build();

        TestPlan saved = testPlanRepository.save(plan);
        auditService.recordEvent(
                tenant.organizationId(),
                tenant.actorUserId(),
                "testing.plan.created",
                "TEST_PLAN",
                saved.getId().toString(),
                "CREATE_PLAN",
                "SUCCESS",
                Map.of("name", saved.getName(), "suiteCount", validSuiteIds.size())
        );
        return saved;
    }

    @Transactional(readOnly = true)
    public List<TestPlan> listPlans(UUID workspaceId, UUID organizationId, String scope,
                                    UUID projectId, TestPlanStatus status) {
        TenantScopeHelper.TenantScope tenant = tenantScopeHelper.resolve(workspaceId, organizationId, scope);
        List<TestPlan> base = projectId != null
                ? testPlanRepository.findAllByWorkspaceIdAndProjectIdAndDeletedAtIsNull(tenant.effectiveWorkspaceId(), projectId)
                : testPlanRepository.findAllByWorkspaceIdAndDeletedAtIsNull(tenant.effectiveWorkspaceId());

        return base.stream()
                .filter(p -> status == null || p.getStatus() == status)
                .toList();
    }

    @Transactional(readOnly = true)
    public TestPlan getPlan(UUID workspaceId, UUID organizationId, String scope, UUID planId) {
        TenantScopeHelper.TenantScope tenant = tenantScopeHelper.resolve(workspaceId, organizationId, scope);
        return testPlanRepository.findByIdAndWorkspaceIdAndDeletedAtIsNull(planId, tenant.effectiveWorkspaceId())
                .orElseThrow(() -> new ResourceNotFoundException("Test plan not found: " + planId));
    }

    @Transactional
    public TestPlan updatePlan(UUID workspaceId, UUID organizationId, String scope,
                               UUID planId, UpdateTestPlanCommand command) {
        TenantScopeHelper.TenantScope tenant = tenantScopeHelper.resolve(workspaceId, organizationId, scope);
        TestPlan existing = testPlanRepository.findByIdAndWorkspaceIdAndDeletedAtIsNull(planId, tenant.effectiveWorkspaceId())
                .orElseThrow(() -> new ResourceNotFoundException("Test plan not found: " + planId));

        if (command.projectId() != null) {
            existing.setProjectId(command.projectId());
        }
        if (command.name() != null && !command.name().isBlank()) {
            existing.setName(command.name().trim());
        }
        if (command.description() != null) {
            existing.setDescription(command.description());
        }
        if (command.targetRelease() != null) {
            existing.setTargetRelease(command.targetRelease());
        }
        if (command.status() != null) {
            existing.setStatus(command.status());
        }
        if (command.suiteIds() != null) {
            existing.setSuiteIds(resolveOwnedSuiteIds(tenant.effectiveWorkspaceId(), command.suiteIds()));
        }

        TestPlan updated = testPlanRepository.save(existing);
        auditService.recordEvent(
                tenant.organizationId(),
                tenant.actorUserId(),
                "testing.plan.updated",
                "TEST_PLAN",
                updated.getId().toString(),
                "UPDATE_PLAN",
                "SUCCESS",
                Map.of("name", updated.getName(), "status", updated.getStatus().name())
        );
        return updated;
    }

    @Transactional
    public void deletePlan(UUID workspaceId, UUID organizationId, String scope, UUID planId) {
        TenantScopeHelper.TenantScope tenant = tenantScopeHelper.resolve(workspaceId, organizationId, scope);
        TestPlan existing = testPlanRepository.findByIdAndWorkspaceIdAndDeletedAtIsNull(planId, tenant.effectiveWorkspaceId())
                .orElseThrow(() -> new ResourceNotFoundException("Test plan not found: " + planId));

        existing.setDeletedAt(Instant.now());
        testPlanRepository.save(existing);
        auditService.recordEvent(
                tenant.organizationId(),
                tenant.actorUserId(),
                "testing.plan.deleted",
                "TEST_PLAN",
                planId.toString(),
                "SOFT_DELETE_PLAN",
                "SUCCESS",
                Map.of("name", existing.getName())
        );
    }

    @Transactional
    public TestRun launchRunFromPlan(UUID workspaceId, UUID organizationId, String scope,
                                     UUID planId, LaunchTestPlanRunCommand command) {
        TenantScopeHelper.TenantScope tenant = tenantScopeHelper.resolve(workspaceId, organizationId, scope);
        TestPlan plan = testPlanRepository.findByIdAndWorkspaceIdAndDeletedAtIsNull(planId, tenant.effectiveWorkspaceId())
                .orElseThrow(() -> new ResourceNotFoundException("Test plan not found: " + planId));

        List<UUID> suiteIds = plan.getSuiteIds() != null ? plan.getSuiteIds() : List.of();
        List<TestSuite> suites = suiteIds.isEmpty()
                ? List.of()
                : testSuiteRepository.findAllByIdInAndWorkspaceId(suiteIds, tenant.effectiveWorkspaceId());

        UUID repositoryId = command != null && command.repositoryId() != null
                ? command.repositoryId()
                : (!suites.isEmpty() ? suites.get(0).getRepositoryId() : plan.getProjectId());
        if (repositoryId == null) {
            throw new IllegalArgumentException("Repository ID is required when launching a test plan without suites.");
        }

        String executionMode = command != null && command.executionMode() != null && !command.executionMode().isBlank()
                ? command.executionMode().trim().toUpperCase(Locale.ROOT)
                : "MANUAL";
        String commitSha = command != null && command.commitSha() != null && !command.commitSha().isBlank()
                ? command.commitSha().trim()
                : DEFAULT_MANUAL_COMMIT_SHA;
        if (commitSha.length() < 7 || commitSha.length() > 40) {
            throw new IllegalArgumentException("Commit SHA must be between 7 and 40 characters");
        }

        List<TestCase> plannedCases = suiteIds.isEmpty()
                ? List.of()
                : testCaseRepository.findAllActiveBySuiteIdInAndWorkspaceId(suiteIds, tenant.effectiveWorkspaceId());

        Instant now = Instant.now();
        TestRun run = TestRun.builder()
                .workspaceId(tenant.effectiveWorkspaceId())
                .organizationId(tenant.organizationId())
                .scope(tenant.scope())
                .repositoryId(repositoryId)
                .commitSha(commitSha)
                .headBranch(command != null ? command.headBranch() : null)
                .workflowName("Plan: " + plan.getName())
                .testPlanId(plan.getId())
                .executionMode(executionMode)
                .status(TestRunStatus.RUNNING)
                .totalTests(plannedCases.size())
                .passedTests(0)
                .failedTests(0)
                .skippedTests(plannedCases.size())
                .durationMs(0L)
                .startedAt(now)
                .createdAt(now)
                .updatedAt(now)
                .build();

        TestRun savedRun = testRunRepository.save(run);

        if (!plannedCases.isEmpty()) {
            List<TestResult> seedResults = plannedCases.stream()
                    .map(tc -> TestResult.builder()
                            .workspaceId(tenant.effectiveWorkspaceId())
                            .organizationId(tenant.organizationId())
                            .scope(tenant.scope())
                            .testRunId(savedRun.getId())
                            .testCaseId(tc.getId())
                            .status(TestResultStatus.SKIPPED)
                            .durationMs(0L)
                            .notes("Seeded from test plan: " + plan.getName())
                            .createdAt(now)
                            .build())
                    .toList();
            testResultRepository.saveAll(seedResults);
        }

        auditService.recordEvent(
                tenant.organizationId(),
                tenant.actorUserId(),
                "testing.plan.run_launched",
                "TEST_RUN",
                savedRun.getId().toString(),
                "LAUNCH_PLAN_RUN",
                "SUCCESS",
                Map.of("planId", planId.toString(), "seededCases", plannedCases.size(), "mode", executionMode)
        );
        return savedRun;
    }

    @Transactional
    public List<TestResult> recordManualResults(UUID workspaceId, UUID organizationId, String scope,
                                                UUID runId, RecordManualResultsCommand command) {
        TenantScopeHelper.TenantScope tenant = tenantScopeHelper.resolve(workspaceId, organizationId, scope);
        TestRun run = testRunRepository.findByIdAndWorkspaceId(runId, tenant.effectiveWorkspaceId())
                .orElseThrow(() -> new ResourceNotFoundException("Test run not found: " + runId));

        List<RecordManualResultsCommand.ManualResultEntry> entries = normalizeEntries(command);
        if (entries.isEmpty()) {
            throw new IllegalArgumentException("At least one manual test result entry is required.");
        }

        List<TestResult> savedResults = new ArrayList<>(entries.size());
        Instant now = Instant.now();

        for (RecordManualResultsCommand.ManualResultEntry entry : entries) {
            TestCase tc = testCaseRepository.findActiveByIdAndWorkspaceId(entry.testCaseId(), tenant.effectiveWorkspaceId())
                    .orElseThrow(() -> new ResourceNotFoundException("Test case not found: " + entry.testCaseId()));

            String stepJson = serializeStepResults(entry.stepResults());
            String executedBy = (entry.executedBy() != null && !entry.executedBy().isBlank())
                    ? entry.executedBy().trim()
                    : tenant.actorUserId();

            TestResult target = testResultRepository
                    .findByWorkspaceIdAndTestRunIdAndTestCaseId(tenant.effectiveWorkspaceId(), run.getId(), tc.getId())
                    .orElseGet(() -> TestResult.builder()
                            .workspaceId(tenant.effectiveWorkspaceId())
                            .organizationId(tenant.organizationId())
                            .scope(tenant.scope())
                            .testRunId(run.getId())
                            .testCaseId(tc.getId())
                            .createdAt(now)
                            .build());

            target.setStatus(entry.status());
            target.setDurationMs(entry.durationMs() != null ? entry.durationMs() : 0L);
            target.setNotes(entry.notes());
            target.setExecutedBy(executedBy);
            target.setStepResultsJson(stepJson);
            target.setErrorMessage(entry.errorMessage());
            if (entry.status() == TestResultStatus.FAILED || entry.status() == TestResultStatus.BLOCKED) {
                target.setFailureFingerprint(FailureFingerprintUtil.computeFingerprint(
                        entry.errorMessage(), entry.notes()));
            } else {
                target.setFailureFingerprint(null);
            }

            TestResult saved = testResultRepository.save(target);
            saved.setName(tc.getName());
            saved.setTestCaseName(tc.getName());
            saved.setClassname(tc.getClassname());
            savedResults.add(saved);
        }

        if (Boolean.TRUE.equals(command.completeRun())) {
            testRunApplicationService.completeTestRun(tenant.effectiveWorkspaceId(), tenant.organizationId(), run.getId());
        } else {
            recomputeRunProgress(tenant.effectiveWorkspaceId(), run);
        }

        auditService.recordEvent(
                tenant.organizationId(),
                tenant.actorUserId(),
                "testing.manual_results.recorded",
                "TEST_RUN",
                runId.toString(),
                "RECORD_MANUAL_RESULTS",
                "SUCCESS",
                Map.of("count", savedResults.size())
        );

        return savedResults;
    }

    private void recomputeRunProgress(UUID workspaceId, TestRun run) {
        List<TestResult> all = testResultRepository.findAllByWorkspaceIdAndTestRunId(workspaceId, run.getId());
        int passed = 0;
        int failed = 0;
        int skipped = 0;
        int blocked = 0;
        long duration = 0L;
        for (TestResult r : all) {
            if (r.getStatus() == TestResultStatus.PASSED) passed++;
            else if (r.getStatus() == TestResultStatus.FAILED) failed++;
            else if (r.getStatus() == TestResultStatus.BLOCKED) blocked++;
            else skipped++;
            if (r.getDurationMs() != null) duration += r.getDurationMs();
        }
        run.setTotalTests(passed + failed + skipped + blocked);
        run.setPassedTests(passed);
        run.setFailedTests(failed);
        run.setSkippedTests(skipped + blocked);
        run.setDurationMs(duration);
        run.setUpdatedAt(Instant.now());
        testRunRepository.save(run);
    }

    private List<UUID> resolveOwnedSuiteIds(UUID workspaceId, List<UUID> requestedIds) {
        if (requestedIds == null || requestedIds.isEmpty()) {
            return List.of();
        }
        List<UUID> distinct = requestedIds.stream().filter(Objects::nonNull).distinct().toList();
        if (distinct.isEmpty()) {
            return List.of();
        }
        List<TestSuite> owned = testSuiteRepository.findAllByIdInAndWorkspaceId(distinct, workspaceId);
        if (owned.size() != distinct.size()) {
            throw new ResourceNotFoundException("One or more referenced test suites were not found in this workspace.");
        }
        return owned.stream().map(TestSuite::getId).toList();
    }

    private List<RecordManualResultsCommand.ManualResultEntry> normalizeEntries(RecordManualResultsCommand command) {
        if (command == null) {
            return List.of();
        }
        if (command.results() != null && !command.results().isEmpty()) {
            return command.results();
        }
        if (command.testCaseId() != null && command.status() != null) {
            return List.of(new RecordManualResultsCommand.ManualResultEntry(
                    command.testCaseId(),
                    command.status(),
                    command.durationMs(),
                    command.notes(),
                    command.executedBy(),
                    command.stepResults(),
                    command.errorMessage()
            ));
        }
        return List.of();
    }

    private String serializeStepResults(List<Map<String, Object>> stepResults) {
        if (stepResults == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(stepResults);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Invalid stepResults format", e);
        }
    }
}
