package com.forgeai.testing.application.service;

import com.forgeai.testing.domain.exception.ResourceNotFoundException;
import com.forgeai.testing.domain.model.*;
import com.forgeai.testing.domain.repository.*;
import lombok.Builder;
import lombok.RequiredArgsConstructor;
import lombok.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class FlakyTestDetectionService {

    private final TestResultRepository testResultRepository;
    private final TestCaseRepository testCaseRepository;
    private final TestRunRepository testRunRepository;
    private final TestCaseQuarantineRepository quarantineRepository;
    private final TenantScopeHelper tenantScopeHelper;
    private final AuditService auditService;

    @org.springframework.beans.factory.annotation.Value("${forgeai.testing.flaky.window-runs:15}")
    private int defaultWindowRuns = 15;

    @org.springframework.beans.factory.annotation.Value("${forgeai.testing.flaky.flip-threshold:0.20}")
    private double flipThreshold = 0.20;

    @Value
    @Builder
    public static class FlakyTestSummary {
        UUID testCaseId;
        String testCaseName;
        String classname;
        String requirementKey;
        int totalRunsEvaluated;
        int flipCount;
        double flipRate;
        boolean quarantined;
        UUID quarantineId;
        String quarantineReason;
        Instant quarantineExpiresAt;
        List<String> recentStatuses;
    }

    @Transactional(readOnly = true)
    public void evaluateAndMarkFlakiness(UUID workspaceId, TestRun currentRun, List<TestResult> incomingResults) {
        if (incomingResults == null || incomingResults.isEmpty()) {
            return;
        }
        String currentCommitSha = currentRun != null ? currentRun.getCommitSha() : null;

        // 1. Check intra-batch multi-attempt flips (e.g. Playwright retries within the same run)
        Map<UUID, Set<TestResultStatus>> statusesByCaseInBatch = new HashMap<>();
        for (TestResult r : incomingResults) {
            if (r.getTestCaseId() != null && (r.getStatus() == TestResultStatus.PASSED || r.getStatus() == TestResultStatus.FAILED)) {
                statusesByCaseInBatch.computeIfAbsent(r.getTestCaseId(), k -> EnumSet.noneOf(TestResultStatus.class))
                        .add(r.getStatus());
            }
        }

        // Cache runs in workspace to detect same-commit transitions across runs
        Map<UUID, String> commitShaByRunId = testRunRepository.findAllByWorkspaceId(workspaceId).stream()
                .filter(r -> r.getId() != null)
                .collect(Collectors.toMap(TestRun::getId, r -> r.getCommitSha() != null ? r.getCommitSha() : "", (a, b) -> a));

        Set<UUID> evaluatedCases = new HashSet<>();
        Map<UUID, Boolean> flakyCache = new HashMap<>();

        for (TestResult r : incomingResults) {
            UUID caseId = r.getTestCaseId();
            if (caseId == null) continue;

            boolean isCaseFlaky = flakyCache.computeIfAbsent(caseId, id -> {
                Set<TestResultStatus> intra = statusesByCaseInBatch.getOrDefault(id, Set.of());
                if (intra.contains(TestResultStatus.PASSED) && intra.contains(TestResultStatus.FAILED)) {
                    return true;
                }
                List<TestResult> history = testResultRepository.findAllByWorkspaceIdAndTestCaseId(workspaceId, id);
                if (history.isEmpty()) {
                    return false;
                }

                // Append incoming final result for case
                List<TestResult> timeline = new ArrayList<>(history);
                incomingResults.stream()
                        .filter(item -> id.equals(item.getTestCaseId()))
                        .forEach(timeline::add);
                timeline.sort(Comparator.comparing(TestResult::getCreatedAt, Comparator.nullsLast(Comparator.naturalOrder())));

                int limit = Math.max(2, defaultWindowRuns);
                if (timeline.size() > limit) {
                    timeline = timeline.subList(timeline.size() - limit, timeline.size());
                }

                // Check same-commit flip across runs
                if (currentCommitSha != null && !currentCommitSha.isBlank()) {
                    boolean hasPassOnCommit = false;
                    boolean hasFailOnCommit = false;
                    for (TestResult tr : timeline) {
                        String sha = tr.getTestRunId() != null && tr.getTestRunId().equals(currentRun.getId())
                                ? currentCommitSha
                                : commitShaByRunId.getOrDefault(tr.getTestRunId(), "");
                        if (currentCommitSha.equals(sha)) {
                            if (tr.getStatus() == TestResultStatus.PASSED) hasPassOnCommit = true;
                            if (tr.getStatus() == TestResultStatus.FAILED) hasFailOnCommit = true;
                        }
                    }
                    if (hasPassOnCommit && hasFailOnCommit) {
                        return true;
                    }
                }

                FlakyMetrics metrics = computeFlakyMetrics(timeline);
                return metrics.flipCount() >= 2 && metrics.flipRate() >= flipThreshold;
            });

            if (isCaseFlaky) {
                r.setIsFlaky(true);
            }
            evaluatedCases.add(caseId);
        }
    }

    @Transactional(readOnly = true)
    public List<FlakyTestSummary> listFlakyTests(UUID workspaceId, UUID organizationId, String scope,
                                                 UUID repositoryId, Integer windowRuns, boolean includeQuarantined) {
        TenantScopeHelper.TenantScope tenant = tenantScopeHelper.resolve(workspaceId, organizationId, scope);
        int window = windowRuns != null && windowRuns > 1 ? Math.min(windowRuns, 100) : defaultWindowRuns;

        List<TestRun> runs = repositoryId != null
                ? testRunRepository.findAllByWorkspaceIdAndRepositoryId(tenant.effectiveWorkspaceId(), repositoryId)
                : testRunRepository.findAllByWorkspaceId(tenant.effectiveWorkspaceId());

        Map<UUID, TestRun> runById = runs.stream()
                .filter(r -> r.getId() != null)
                .collect(Collectors.toMap(TestRun::getId, r -> r, (a, b) -> a));

        List<TestCase> cases = testCaseRepository.findAllActiveByWorkspaceId(tenant.effectiveWorkspaceId());
        Instant now = Instant.now();
        Map<UUID, TestCaseQuarantine> activeQuarantines = quarantineRepository
                .findAllActiveByWorkspaceId(tenant.effectiveWorkspaceId()).stream()
                .filter(q -> q.isCurrentlyActive(now))
                .collect(Collectors.toMap(TestCaseQuarantine::getTestCaseId, q -> q, (a, b) -> a));

        List<FlakyTestSummary> summaries = new ArrayList<>();
        for (TestCase tc : cases) {
            List<TestResult> allResults = testResultRepository.findAllByWorkspaceIdAndTestCaseId(
                    tenant.effectiveWorkspaceId(), tc.getId());
            if (repositoryId != null) {
                allResults = allResults.stream()
                        .filter(r -> r.getTestRunId() != null && runById.containsKey(r.getTestRunId()))
                        .toList();
            }
            if (allResults.isEmpty()) continue;

            List<TestResult> sorted = allResults.stream()
                    .sorted(Comparator.comparing(TestResult::getCreatedAt, Comparator.nullsLast(Comparator.naturalOrder())))
                    .toList();
            if (sorted.size() > window) {
                sorted = sorted.subList(sorted.size() - window, sorted.size());
            }

            boolean sameCommitFlip = detectSameCommitFlip(sorted, runById);
            boolean explicitFlakyFlag = sorted.stream().anyMatch(r -> Boolean.TRUE.equals(r.getIsFlaky()));
            FlakyMetrics metrics = computeFlakyMetrics(sorted);

            boolean isFlaky = sameCommitFlip || explicitFlakyFlag
                    || (metrics.flipCount() >= 2 && metrics.flipRate() >= flipThreshold);
            if (!isFlaky) {
                continue;
            }

            TestCaseQuarantine q = activeQuarantines.get(tc.getId());
            if (!includeQuarantined && q != null) {
                continue;
            }

            summaries.add(FlakyTestSummary.builder()
                    .testCaseId(tc.getId())
                    .testCaseName(tc.getName())
                    .classname(tc.getClassname())
                    .requirementKey(tc.getRequirementKey())
                    .totalRunsEvaluated(sorted.size())
                    .flipCount(metrics.flipCount())
                    .flipRate(metrics.flipRate())
                    .quarantined(q != null)
                    .quarantineId(q != null ? q.getId() : null)
                    .quarantineReason(q != null ? q.getReason() : null)
                    .quarantineExpiresAt(q != null ? q.getExpiresAt() : null)
                    .recentStatuses(sorted.stream().map(r -> r.getStatus().name()).toList())
                    .build());
        }

        summaries.sort(Comparator.comparingDouble(FlakyTestSummary::getFlipRate).reversed()
                .thenComparingInt(FlakyTestSummary::getFlipCount).reversed());
        return summaries;
    }

    @Transactional
    public TestCaseQuarantine quarantineTestCase(UUID workspaceId, UUID organizationId, String scope,
                                                   UUID caseId, String reason, Instant expiresAt) {
        TenantScopeHelper.TenantScope tenant = tenantScopeHelper.resolve(workspaceId, organizationId, scope);
        TestCase tc = testCaseRepository.findActiveByIdAndWorkspaceId(caseId, tenant.effectiveWorkspaceId())
                .orElseThrow(() -> new ResourceNotFoundException("Test case not found: " + caseId));

        Instant now = Instant.now();
        Optional<TestCaseQuarantine> existingOpt = quarantineRepository.findActiveByWorkspaceIdAndTestCaseId(
                tenant.effectiveWorkspaceId(), tc.getId());

        TestCaseQuarantine record = existingOpt.orElseGet(() -> TestCaseQuarantine.builder()
                .workspaceId(tenant.effectiveWorkspaceId())
                .organizationId(tenant.organizationId())
                .scope(tenant.scope())
                .testCaseId(tc.getId())
                .quarantinedBy(tenant.actorUserId())
                .quarantinedAt(now)
                .build());

        record.setReason(reason);
        record.setExpiresAt(expiresAt);
        record.setActive(true);
        record.setQuarantinedBy(tenant.actorUserId());
        record.setQuarantinedAt(now);

        TestCaseQuarantine saved = quarantineRepository.save(record);
        auditService.recordEvent(
                tenant.organizationId(),
                tenant.actorUserId(),
                "testing.case.quarantined",
                "TEST_CASE",
                tc.getId().toString(),
                "QUARANTINE_TEST_CASE",
                "SUCCESS",
                Map.of("reason", reason != null ? reason : "", "testName", tc.getName())
        );
        return saved;
    }

    @Transactional
    public void unquarantineTestCase(UUID workspaceId, UUID organizationId, String scope, UUID caseId) {
        TenantScopeHelper.TenantScope tenant = tenantScopeHelper.resolve(workspaceId, organizationId, scope);
        testCaseRepository.findActiveByIdAndWorkspaceId(caseId, tenant.effectiveWorkspaceId())
                .orElseThrow(() -> new ResourceNotFoundException("Test case not found: " + caseId));

        quarantineRepository.findActiveByWorkspaceIdAndTestCaseId(tenant.effectiveWorkspaceId(), caseId)
                .ifPresent(q -> {
                    q.setActive(false);
                    quarantineRepository.save(q);
                });

        auditService.recordEvent(
                tenant.organizationId(),
                tenant.actorUserId(),
                "testing.case.unquarantined",
                "TEST_CASE",
                caseId.toString(),
                "UNQUARANTINE_TEST_CASE",
                "SUCCESS",
                Map.of()
        );
    }

    private boolean detectSameCommitFlip(List<TestResult> results, Map<UUID, TestRun> runById) {
        Map<String, Set<TestResultStatus>> statusesBySha = new HashMap<>();
        for (TestResult r : results) {
            TestRun run = r.getTestRunId() != null ? runById.get(r.getTestRunId()) : null;
            if (run != null && run.getCommitSha() != null && !run.getCommitSha().isBlank()
                    && (r.getStatus() == TestResultStatus.PASSED || r.getStatus() == TestResultStatus.FAILED)) {
                statusesBySha.computeIfAbsent(run.getCommitSha(), k -> EnumSet.noneOf(TestResultStatus.class))
                        .add(r.getStatus());
            }
        }
        return statusesBySha.values().stream()
                .anyMatch(s -> s.contains(TestResultStatus.PASSED) && s.contains(TestResultStatus.FAILED));
    }

    private record FlakyMetrics(int flipCount, double flipRate) {}

    private FlakyMetrics computeFlakyMetrics(List<TestResult> timeline) {
        List<TestResultStatus> outcomes = timeline.stream()
                .map(TestResult::getStatus)
                .filter(s -> s == TestResultStatus.PASSED || s == TestResultStatus.FAILED)
                .toList();
        if (outcomes.size() < 2) {
            return new FlakyMetrics(0, 0.0);
        }
        int flips = 0;
        for (int i = 1; i < outcomes.size(); i++) {
            if (outcomes.get(i) != outcomes.get(i - 1)) {
                flips++;
            }
        }
        double rate = Math.round(((double) flips / (outcomes.size() - 1)) * 10000.0) / 10000.0;
        return new FlakyMetrics(flips, rate);
    }
}
