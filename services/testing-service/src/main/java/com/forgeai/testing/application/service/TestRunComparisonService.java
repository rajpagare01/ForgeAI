package com.forgeai.testing.application.service;

import com.forgeai.testing.domain.exception.ResourceNotFoundException;
import com.forgeai.testing.domain.model.*;
import com.forgeai.testing.domain.repository.TestCaseQuarantineRepository;
import com.forgeai.testing.domain.repository.TestCaseRepository;
import com.forgeai.testing.domain.repository.TestResultRepository;
import com.forgeai.testing.domain.repository.TestRunRepository;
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
public class TestRunComparisonService {

    private final TestRunRepository testRunRepository;
    private final TestResultRepository testResultRepository;
    private final TestCaseRepository testCaseRepository;
    private final TestCaseQuarantineRepository quarantineRepository;
    private final TenantScopeHelper tenantScopeHelper;

    @Value
    @Builder
    public static class DiffEntry {
        UUID testCaseId;
        String testCaseName;
        String classname;
        String requirementKey;
        String category;
        String changeType;
        TestResultStatus baselineStatus;
        TestResultStatus currentStatus;
        String failureFingerprint;
        String errorMessage;
        boolean flaky;
        boolean quarantined;
    }

    @Value
    @Builder
    public static class FailureCluster {
        String failureFingerprint;
        String sampleErrorMessage;
        int count;
        List<DiffEntry> failures;
    }

    @Value
    @Builder
    public static class ComparisonSummary {
        int newFailuresCount;
        int existingFailuresCount;
        int newlyFixedCount;
        int flakyCount;
        int addedOrRemovedCount;
        int failureClustersCount;
    }

    @Value
    @Builder
    public static class RunComparisonResponse {
        UUID runId;
        UUID baselineRunId;
        ComparisonSummary summary;
        List<DiffEntry> newFailures;
        List<DiffEntry> existingFailures;
        List<DiffEntry> newlyFixed;
        List<DiffEntry> flaky;
        List<DiffEntry> addedOrRemoved;
        List<FailureCluster> failureClusters;
    }

    @Transactional(readOnly = true)
    public RunComparisonResponse compareRuns(UUID workspaceId, UUID organizationId, String scope,
                                             UUID runId, UUID baselineRunId) {
        TenantScopeHelper.TenantScope tenant = tenantScopeHelper.resolve(workspaceId, organizationId, scope);
        UUID wsId = tenant.effectiveWorkspaceId();

        testRunRepository.findByIdAndWorkspaceId(runId, wsId)
                .orElseThrow(() -> new ResourceNotFoundException("Target test run not found: " + runId));
        testRunRepository.findByIdAndWorkspaceId(baselineRunId, wsId)
                .orElseThrow(() -> new ResourceNotFoundException("Baseline test run not found: " + baselineRunId));

        Map<UUID, TestResult> targetByCase = collapseByCase(testResultRepository.findAllByWorkspaceIdAndTestRunId(wsId, runId));
        Map<UUID, TestResult> baselineByCase = collapseByCase(testResultRepository.findAllByWorkspaceIdAndTestRunId(wsId, baselineRunId));

        Set<UUID> allCaseIds = new LinkedHashSet<>();
        allCaseIds.addAll(targetByCase.keySet());
        allCaseIds.addAll(baselineByCase.keySet());

        Map<UUID, TestCase> caseMap = allCaseIds.isEmpty()
                ? Map.of()
                : testCaseRepository.findAllByIdInAndWorkspaceId(allCaseIds, wsId).stream()
                        .collect(Collectors.toMap(TestCase::getId, tc -> tc, (a, b) -> a));

        Instant now = Instant.now();
        Set<UUID> quarantinedIds = quarantineRepository.findAllActiveByWorkspaceIdAndTestCaseIdIn(wsId, allCaseIds).stream()
                .filter(q -> q.isCurrentlyActive(now))
                .map(TestCaseQuarantine::getTestCaseId)
                .collect(Collectors.toSet());

        List<DiffEntry> newFailures = new ArrayList<>();
        List<DiffEntry> existingFailures = new ArrayList<>();
        List<DiffEntry> newlyFixed = new ArrayList<>();
        List<DiffEntry> flaky = new ArrayList<>();
        List<DiffEntry> addedOrRemoved = new ArrayList<>();
        Map<String, List<DiffEntry>> clusterMap = new LinkedHashMap<>();

        for (UUID caseId : allCaseIds) {
            TestResult baseRes = baselineByCase.get(caseId);
            TestResult currRes = targetByCase.get(caseId);
            TestCase tc = caseMap.get(caseId);
            String name = tc != null ? tc.getName() : caseId.toString();
            String classname = tc != null ? tc.getClassname() : null;
            String reqKey = tc != null ? tc.getRequirementKey() : null;
            boolean quarantined = quarantinedIds.contains(caseId);

            if (baseRes != null && currRes != null) {
                boolean isFlaky = Boolean.TRUE.equals(currRes.getIsFlaky()) || Boolean.TRUE.equals(baseRes.getIsFlaky());
                String category;
                if (isFlaky) {
                    category = "FLAKY";
                } else if (isFailure(currRes.getStatus()) && !isFailure(baseRes.getStatus())) {
                    category = "NEW_FAILURES";
                } else if (isFailure(currRes.getStatus()) && isFailure(baseRes.getStatus())) {
                    category = "EXISTING_FAILURES";
                } else if (currRes.getStatus() == TestResultStatus.PASSED && isFailure(baseRes.getStatus())) {
                    category = "NEWLY_FIXED";
                } else {
                    category = null;
                }

                if (category != null) {
                    DiffEntry entry = DiffEntry.builder()
                            .testCaseId(caseId)
                            .testCaseName(name)
                            .classname(classname)
                            .requirementKey(reqKey)
                            .category(category)
                            .changeType("MODIFIED")
                            .baselineStatus(baseRes.getStatus())
                            .currentStatus(currRes.getStatus())
                            .failureFingerprint(currRes.getFailureFingerprint())
                            .errorMessage(currRes.getErrorMessage())
                            .flaky(isFlaky)
                            .quarantined(quarantined)
                            .build();

                    switch (category) {
                        case "FLAKY" -> flaky.add(entry);
                        case "NEW_FAILURES" -> newFailures.add(entry);
                        case "EXISTING_FAILURES" -> existingFailures.add(entry);
                        case "NEWLY_FIXED" -> newlyFixed.add(entry);
                        default -> {}
                    }
                    if (isFailure(currRes.getStatus()) && currRes.getFailureFingerprint() != null) {
                        clusterMap.computeIfAbsent(currRes.getFailureFingerprint(), k -> new ArrayList<>()).add(entry);
                    }
                }
            } else if (currRes != null) {
                DiffEntry entry = DiffEntry.builder()
                        .testCaseId(caseId)
                        .testCaseName(name)
                        .classname(classname)
                        .requirementKey(reqKey)
                        .category("ADDED_OR_REMOVED")
                        .changeType("ADDED")
                        .baselineStatus(null)
                        .currentStatus(currRes.getStatus())
                        .failureFingerprint(currRes.getFailureFingerprint())
                        .errorMessage(currRes.getErrorMessage())
                        .flaky(Boolean.TRUE.equals(currRes.getIsFlaky()))
                        .quarantined(quarantined)
                        .build();
                addedOrRemoved.add(entry);
                if (isFailure(currRes.getStatus()) && currRes.getFailureFingerprint() != null) {
                    clusterMap.computeIfAbsent(currRes.getFailureFingerprint(), k -> new ArrayList<>()).add(entry);
                }
            } else if (baseRes != null) {
                addedOrRemoved.add(DiffEntry.builder()
                        .testCaseId(caseId)
                        .testCaseName(name)
                        .classname(classname)
                        .requirementKey(reqKey)
                        .category("ADDED_OR_REMOVED")
                        .changeType("REMOVED")
                        .baselineStatus(baseRes.getStatus())
                        .currentStatus(null)
                        .failureFingerprint(baseRes.getFailureFingerprint())
                        .errorMessage(baseRes.getErrorMessage())
                        .flaky(Boolean.TRUE.equals(baseRes.getIsFlaky()))
                        .quarantined(quarantined)
                        .build());
            }
        }

        List<FailureCluster> clusters = clusterMap.entrySet().stream()
                .map(e -> FailureCluster.builder()
                        .failureFingerprint(e.getKey())
                        .sampleErrorMessage(e.getValue().get(0).getErrorMessage())
                        .count(e.getValue().size())
                        .failures(e.getValue())
                        .build())
                .sorted(Comparator.comparingInt(FailureCluster::getCount).reversed())
                .toList();

        return RunComparisonResponse.builder()
                .runId(runId)
                .baselineRunId(baselineRunId)
                .summary(ComparisonSummary.builder()
                        .newFailuresCount(newFailures.size())
                        .existingFailuresCount(existingFailures.size())
                        .newlyFixedCount(newlyFixed.size())
                        .flakyCount(flaky.size())
                        .addedOrRemovedCount(addedOrRemoved.size())
                        .failureClustersCount(clusters.size())
                        .build())
                .newFailures(newFailures)
                .existingFailures(existingFailures)
                .newlyFixed(newlyFixed)
                .flaky(flaky)
                .addedOrRemoved(addedOrRemoved)
                .failureClusters(clusters)
                .build();
    }

    private boolean isFailure(TestResultStatus status) {
        return status == TestResultStatus.FAILED || status == TestResultStatus.BLOCKED;
    }

    private Map<UUID, TestResult> collapseByCase(List<TestResult> results) {
        Map<UUID, TestResult> collapsed = new LinkedHashMap<>();
        for (TestResult r : results) {
            if (r.getTestCaseId() == null) continue;
            TestResult existing = collapsed.get(r.getTestCaseId());
            if (existing == null) {
                collapsed.put(r.getTestCaseId(), r);
            } else {
                boolean wasFlaky = Boolean.TRUE.equals(existing.getIsFlaky()) || Boolean.TRUE.equals(r.getIsFlaky())
                        || existing.getStatus() != r.getStatus();
                int existingAttempt = existing.getAttemptNumber() != null ? existing.getAttemptNumber() : 1;
                int newAttempt = r.getAttemptNumber() != null ? r.getAttemptNumber() : 1;
                if (newAttempt >= existingAttempt) {
                    if (wasFlaky) r.setIsFlaky(true);
                    collapsed.put(r.getTestCaseId(), r);
                } else if (wasFlaky) {
                    existing.setIsFlaky(true);
                }
            }
        }
        return collapsed;
    }
}
