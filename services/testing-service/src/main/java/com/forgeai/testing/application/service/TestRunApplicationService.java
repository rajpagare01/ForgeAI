package com.forgeai.testing.application.service;

import com.forgeai.testing.application.command.CreateTestRunCommand;
import com.forgeai.testing.domain.event.TestRunCompletedEvent;
import com.forgeai.testing.domain.event.TestRunFailedEvent;
import com.forgeai.testing.domain.exception.ResourceNotFoundException;
import com.forgeai.testing.domain.model.TestCase;
import com.forgeai.testing.domain.model.TestResult;
import com.forgeai.testing.domain.model.TestResultStatus;
import com.forgeai.testing.domain.model.TestRun;
import com.forgeai.testing.domain.model.TestRunStatus;
import com.forgeai.testing.domain.repository.TestCaseRepository;
import com.forgeai.testing.domain.repository.TestResultRepository;
import com.forgeai.testing.domain.repository.TestRunRepository;
import com.forgeai.testing.infrastructure.outbox.OutboxService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class TestRunApplicationService {

    private final TestRunRepository testRunRepository;
    private final TestResultRepository testResultRepository;
    private final TestCaseRepository testCaseRepository;
    private final OutboxService outboxService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private TestRunEventStreamService eventStreamService;

    private UUID resolveWorkspace(UUID workspaceId, UUID organizationId) {
        if (organizationId != null)
            return organizationId;
        if (workspaceId != null)
            return workspaceId;
        throw new IllegalArgumentException("Workspace ID or Organization ID must be provided via tenant context");
    }

    private String resolveScope(String scope, UUID organizationId) {
        if (organizationId != null)
            return "ORGANIZATION";
        if (scope != null)
            return scope;
        return "PERSONAL";
    }

    @Transactional
    public TestRun createTestRun(UUID organizationId, CreateTestRunCommand command) {
        return createTestRun(organizationId, organizationId, "ORGANIZATION", command);
    }

    @Transactional
    public TestRun createTestRun(UUID workspaceId, UUID organizationId, String scope, CreateTestRunCommand command) {
        UUID effectiveWsId = resolveWorkspace(workspaceId, organizationId);
        String effectiveScope = resolveScope(scope, organizationId);

        Instant now = Instant.now();
        TestRun run = TestRun.builder()
                .workspaceId(effectiveWsId)
                .organizationId(organizationId)
                .scope(effectiveScope)
                .repositoryId(command.repositoryId())
                .commitSha(command.commitSha() != null ? command.commitSha().trim() : null)
                .pullRequestNumber(command.pullRequestNumber())
                .workflowRunId(command.workflowRunId())
                .status(TestRunStatus.RUNNING)
                .totalTests(0)
                .passedTests(0)
                .failedTests(0)
                .skippedTests(0)
                .durationMs(0L)
                .startedAt(now)
                .createdAt(now)
                .build();

        TestRun saved = testRunRepository.save(run);
        log.info("Created test run: id={}, wsId={}, orgId={}, repo={}, commit={}",
                saved.getId(), effectiveWsId, organizationId, command.repositoryId(), command.commitSha());
        return saved;
    }

    @Transactional(readOnly = true)
    public TestRun getTestRun(UUID organizationId, UUID runId) {
        return getTestRun(organizationId, organizationId, runId);
    }

    @Transactional(readOnly = true)
    public TestRun getTestRun(UUID workspaceId, UUID organizationId, UUID runId) {
        UUID effectiveWsId = resolveWorkspace(workspaceId, organizationId);
        return testRunRepository.findByIdAndWorkspaceId(runId, effectiveWsId)
                .orElseThrow(() -> new ResourceNotFoundException("Test run not found: " + runId));
    }

    @Transactional
    public TestRun completeTestRun(UUID organizationId, UUID runId) {
        return completeTestRun(organizationId, organizationId, runId);
    }

    @Transactional
    public TestRun completeTestRun(UUID workspaceId, UUID organizationId, UUID runId) {
        UUID effectiveWsId = resolveWorkspace(workspaceId, organizationId);

        TestRun run = testRunRepository.findByIdAndWorkspaceId(runId, effectiveWsId)
                .orElseThrow(() -> new ResourceNotFoundException("Test run not found: " + runId));

        List<TestResult> results = testResultRepository.findAllByWorkspaceIdAndTestRunId(effectiveWsId, runId);

        int passed = 0;
        int failed = 0;
        int skipped = 0;
        int blocked = 0;
        long duration = 0L;

        for (TestResult r : results) {
            if (r.getStatus() == TestResultStatus.PASSED) {
                passed++;
            } else if (r.getStatus() == TestResultStatus.FAILED) {
                failed++;
            } else if (r.getStatus() == TestResultStatus.BLOCKED) {
                blocked++;
            } else if (r.getStatus() == TestResultStatus.SKIPPED) {
                skipped++;
            }
            if (r.getDurationMs() != null) {
                duration += r.getDurationMs();
            }
        }

        if (blocked > 0) {
            run.finalizeRun(passed, failed, skipped, blocked, duration);
        } else {
            run.finalizeRun(passed, failed, skipped, duration);
        }
        TestRun updated = testRunRepository.save(run);

        if (failed > 0) {
            TestRunFailedEvent failedEvent = TestRunFailedEvent.builder()
                    .testRunId(updated.getId())
                    .organizationId(updated.getOrganizationId())
                    .workspaceId(updated.getWorkspaceId())
                    .scope(updated.getScope())
                    .repositoryId(updated.getRepositoryId())
                    .commitSha(updated.getCommitSha())
                    .totalTests(updated.getTotalTests())
                    .failedTests(failed)
                    .timestamp(Instant.now())
                    .build();
            outboxService.publish(failedEvent, "run-complete-" + updated.getId());
        } else {
            TestRunCompletedEvent completedEvent = TestRunCompletedEvent.builder()
                    .testRunId(updated.getId())
                    .organizationId(updated.getOrganizationId())
                    .workspaceId(updated.getWorkspaceId())
                    .scope(updated.getScope())
                    .repositoryId(updated.getRepositoryId())
                    .commitSha(updated.getCommitSha())
                    .totalTests(updated.getTotalTests())
                    .passedTests(passed)
                    .failedTests(failed)
                    .skippedTests(skipped)
                    .durationMs(duration)
                    .timestamp(Instant.now())
                    .build();
            outboxService.publish(completedEvent, "run-complete-" + updated.getId());
        }

        log.info("Finalized test run: id={}, status={}, total={}, passed={}, failed={}, skipped={}",
                updated.getId(), updated.getStatus(), updated.getTotalTests(), passed, failed, skipped);
        if (eventStreamService != null) {
            eventStreamService.publish(new com.forgeai.testing.presentation.dto.TestRunStreamEvent(
                    "RUN_COMPLETED",
                    updated.getWorkspaceId(),
                    updated.getId(),
                    updated.getRepositoryId(),
                    updated.getStatus() != null ? updated.getStatus().name() : "PASSED",
                    java.util.Map.of(
                            "totalTests", updated.getTotalTests() != null ? updated.getTotalTests() : 0,
                            "passedTests", passed,
                            "failedTests", failed,
                            "skippedTests", updated.getSkippedTests() != null ? updated.getSkippedTests() : 0),
                    Instant.now()));
        }
        return updated;
    }

    @Transactional(readOnly = true)
    public List<TestRun> listTestRuns(UUID organizationId, UUID repositoryId, String commitSha) {
        return listTestRuns(organizationId, organizationId, repositoryId, commitSha);
    }

    @Transactional(readOnly = true)
    public List<TestRun> listTestRuns(UUID workspaceId, UUID organizationId, UUID repositoryId, String commitSha) {
        UUID effectiveWsId = resolveWorkspace(workspaceId, organizationId);
        List<TestRun> rawRuns;
        if (commitSha != null && !commitSha.isBlank()) {
            rawRuns = testRunRepository.findAllByWorkspaceIdAndCommitSha(effectiveWsId, commitSha.trim());
        } else if (repositoryId != null) {
            rawRuns = testRunRepository.findAllByWorkspaceIdAndRepositoryId(effectiveWsId, repositoryId);
        } else {
            rawRuns = testRunRepository.findAllByWorkspaceId(effectiveWsId);
        }
        return rawRuns.stream()
                .sorted(MOST_RECENT_FIRST)
                .toList();
    }

    private static final java.util.Comparator<TestRun> MOST_RECENT_FIRST = java.util.Comparator
            .comparing(
                    (TestRun r) -> r.getStartedAt() != null ? r.getStartedAt() : r.getCreatedAt(),
                    java.util.Comparator.nullsLast(java.util.Comparator.reverseOrder()))
            .thenComparing(TestRun::getRunNumber, java.util.Comparator.nullsLast(java.util.Comparator.reverseOrder()))
            .thenComparing(TestRun::getWorkflowRunId,
                    java.util.Comparator.nullsLast(java.util.Comparator.reverseOrder()))
            .thenComparing(TestRun::getCreatedAt, java.util.Comparator.nullsLast(java.util.Comparator.reverseOrder()))
            .thenComparing(r -> r.getId() != null ? r.getId().toString() : "", java.util.Comparator.naturalOrder());

    @Transactional(readOnly = true)
    public List<TestResult> getTestResults(UUID organizationId, UUID runId) {
        return getTestResults(organizationId, organizationId, runId);
    }

    @Transactional(readOnly = true)
    public List<TestResult> getTestResults(UUID workspaceId, UUID organizationId, UUID runId) {
        return searchTestResults(workspaceId, organizationId, runId,
                com.forgeai.testing.application.dto.TestResultSearchCriteria.builder().build()).items();
    }

    @Transactional(readOnly = true)
    public com.forgeai.testing.application.dto.TestResultPage searchTestResults(
            UUID workspaceId,
            UUID organizationId,
            UUID runId,
            com.forgeai.testing.application.dto.TestResultSearchCriteria criteria) {
        UUID effectiveWsId = resolveWorkspace(workspaceId, organizationId);
        List<TestResult> results = testResultRepository.findAllByWorkspaceIdAndTestRunId(effectiveWsId, runId);
        List<UUID> tcIds = results.stream()
                .map(TestResult::getTestCaseId)
                .filter(java.util.Objects::nonNull)
                .distinct()
                .toList();

        java.util.Map<UUID, TestCase> tcById = tcIds.isEmpty()
                ? java.util.Map.of()
                : testCaseRepository.findAllByIdInAndWorkspaceId(tcIds, effectiveWsId)
                        .stream()
                        .collect(java.util.stream.Collectors.toMap(TestCase::getId, tc -> tc, (a, b) -> a));

        for (TestResult r : results) {
            if (r.getTestCaseId() != null) {
                TestCase tc = tcById.get(r.getTestCaseId());
                if (tc != null) {
                    r.setName(tc.getName());
                    r.setTestCaseName(tc.getName());
                    r.setClassname(tc.getClassname());
                }
            }
        }

        if (criteria == null || !criteria.hasQueryOrPagination()) {
            int total = results.size();
            return new com.forgeai.testing.application.dto.TestResultPage(
                    results, total, 0, total, total == 0 ? 0 : 1);
        }

        String lowerQuery = criteria.query() != null && !criteria.query().isBlank()
                ? criteria.query().trim().toLowerCase(java.util.Locale.ROOT)
                : null;

        java.util.stream.Stream<TestResult> stream = results.stream();
        if (criteria.status() != null) {
            stream = stream.filter(r -> r.getStatus() == criteria.status());
        }
        if (criteria.suiteId() != null) {
            stream = stream.filter(r -> {
                TestCase tc = r.getTestCaseId() != null ? tcById.get(r.getTestCaseId()) : null;
                return tc != null && criteria.suiteId().equals(tc.getSuiteId());
            });
        }
        if (Boolean.TRUE.equals(criteria.flakyOnly())) {
            stream = stream.filter(r -> Boolean.TRUE.equals(r.getIsFlaky()));
        }
        if (lowerQuery != null) {
            stream = stream.filter(r ->
                    (r.getName() != null && r.getName().toLowerCase(java.util.Locale.ROOT).contains(lowerQuery))
                    || (r.getClassname() != null && r.getClassname().toLowerCase(java.util.Locale.ROOT).contains(lowerQuery))
                    || (r.getErrorMessage() != null && r.getErrorMessage().toLowerCase(java.util.Locale.ROOT).contains(lowerQuery)));
        }

        List<TestResult> filtered = stream.toList();
        if (criteria.sortBy() != null && !criteria.sortBy().isBlank()) {
            java.util.Comparator<TestResult> comparator = switch (criteria.sortBy().trim()) {
                case "name", "testCaseName" -> java.util.Comparator.comparing(
                        r -> r.getName() != null ? r.getName() : "",
                        String.CASE_INSENSITIVE_ORDER);
                case "status" -> java.util.Comparator.comparing(
                        r -> r.getStatus() != null ? r.getStatus().name() : "");
                case "durationMs" -> java.util.Comparator.comparing(
                        r -> r.getDurationMs() != null ? r.getDurationMs() : 0L);
                default -> java.util.Comparator.comparing(
                        TestResult::getCreatedAt,
                        java.util.Comparator.nullsLast(java.util.Comparator.naturalOrder()));
            };
            if ("desc".equalsIgnoreCase(criteria.sortDir())) {
                comparator = comparator.reversed();
            }
            filtered = filtered.stream().sorted(comparator).toList();
        }

        long totalCount = filtered.size();
        if (criteria.page() == null && criteria.size() == null) {
            return new com.forgeai.testing.application.dto.TestResultPage(
                    filtered, totalCount, 0, (int) totalCount, totalCount == 0 ? 0 : 1);
        }

        int page = criteria.page() != null ? Math.max(0, criteria.page()) : 0;
        int size = criteria.size() != null ? Math.max(1, Math.min(500, criteria.size())) : 50;
        int fromIndex = Math.min(page * size, filtered.size());
        int toIndex = Math.min(fromIndex + size, filtered.size());
        int totalPages = filtered.isEmpty() ? 0 : (int) Math.ceil((double) totalCount / size);

        return new com.forgeai.testing.application.dto.TestResultPage(
                filtered.subList(fromIndex, toIndex),
                totalCount,
                page,
                size,
                totalPages
        );
    }
}
