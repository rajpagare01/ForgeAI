package com.forgeai.testing.application.service;

import com.forgeai.testing.domain.model.*;
import com.forgeai.testing.domain.repository.*;
import lombok.Builder;
import lombok.RequiredArgsConstructor;
import lombok.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class TestAnalyticsService {

    private final TestRunRepository testRunRepository;
    private final TestResultRepository testResultRepository;
    private final TestCaseRepository testCaseRepository;
    private final TestRetentionPolicyRepository retentionPolicyRepository;
    private final TenantScopeHelper tenantScopeHelper;

    @Value
    @Builder
    public static class DailyTrendPoint {
        String date;
        int totalRuns;
        int passedRuns;
        int failedRuns;
        int totalTests;
        int passedTests;
        BigDecimal passRatePct;
        long avgDurationMs;
    }

    @Value
    @Builder
    public static class RequirementFailureHotspot {
        String requirementKey;
        long failedCount;
        long totalExecutions;
        BigDecimal failureRatePct;
    }

    @Value
    @Builder
    public static class AnalyticsTrendsResponse {
        int days;
        int totalRuns;
        long avgRunDurationMs;
        BigDecimal overallPassRatePct;
        double mttfHours;
        long mttfMs;
        int resolvedBreakagesCount;
        List<DailyTrendPoint> dailyTrends;
        List<RequirementFailureHotspot> topFailingRequirements;
    }

    @Value
    @Builder
    public static class DurationRegressionEntry {
        UUID testCaseId;
        String testCaseName;
        String classname;
        UUID latestRunId;
        long latestDurationMs;
        long historicalP95Ms;
        double slowdownRatio;
        int sampleCount;
    }

    @Transactional(readOnly = true)
    public AnalyticsTrendsResponse getTrends(UUID workspaceId, UUID organizationId, String scope,
                                             UUID repositoryId, Integer days) {
        TenantScopeHelper.TenantScope tenant = tenantScopeHelper.resolve(workspaceId, organizationId, scope);
        UUID wsId = tenant.effectiveWorkspaceId();
        int effectiveDays = days != null ? Math.max(1, Math.min(days, 365)) : 30;
        Instant cutoff = Instant.now().minus(effectiveDays, ChronoUnit.DAYS);

        List<TestRun> allRuns = repositoryId != null
                ? testRunRepository.findAllByWorkspaceIdAndRepositoryId(wsId, repositoryId)
                : testRunRepository.findAllByWorkspaceId(wsId);

        List<TestRun> windowRuns = allRuns.stream()
                .filter(r -> {
                    Instant ts = r.getStartedAt() != null ? r.getStartedAt() : r.getCreatedAt();
                    return ts != null && !ts.isBefore(cutoff);
                })
                .sorted(Comparator.comparing(r -> r.getStartedAt() != null ? r.getStartedAt() : r.getCreatedAt()))
                .toList();

        Map<LocalDate, List<TestRun>> byDay = new TreeMap<>();
        long sumDuration = 0L;
        long sumTotalTests = 0L;
        long sumPassedTests = 0L;
        for (TestRun run : windowRuns) {
            Instant ts = run.getStartedAt() != null ? run.getStartedAt() : run.getCreatedAt();
            LocalDate day = ts.atZone(ZoneOffset.UTC).toLocalDate();
            byDay.computeIfAbsent(day, k -> new ArrayList<>()).add(run);
            if (run.getDurationMs() != null) sumDuration += run.getDurationMs();
            if (run.getTotalTests() != null) sumTotalTests += run.getTotalTests();
            if (run.getPassedTests() != null) sumPassedTests += run.getPassedTests();
        }

        List<DailyTrendPoint> dailyTrends = new ArrayList<>();
        for (Map.Entry<LocalDate, List<TestRun>> entry : byDay.entrySet()) {
            List<TestRun> dayRuns = entry.getValue();
            int passedRuns = (int) dayRuns.stream().filter(r -> r.getStatus() == TestRunStatus.PASSED).count();
            int failedRuns = (int) dayRuns.stream().filter(r -> r.getStatus() == TestRunStatus.FAILED).count();
            int dayTotalTests = dayRuns.stream().mapToInt(r -> r.getTotalTests() != null ? r.getTotalTests() : 0).sum();
            int dayPassedTests = dayRuns.stream().mapToInt(r -> r.getPassedTests() != null ? r.getPassedTests() : 0).sum();
            long dayAvgDur = dayRuns.isEmpty() ? 0L : Math.round(dayRuns.stream()
                    .mapToLong(r -> r.getDurationMs() != null ? r.getDurationMs() : 0L)
                    .average()
                    .orElse(0.0));
            dailyTrends.add(DailyTrendPoint.builder()
                    .date(entry.getKey().toString())
                    .totalRuns(dayRuns.size())
                    .passedRuns(passedRuns)
                    .failedRuns(failedRuns)
                    .totalTests(dayTotalTests)
                    .passedTests(dayPassedTests)
                    .passRatePct(pct(dayPassedTests, dayTotalTests))
                    .avgDurationMs(dayAvgDur)
                    .build());
        }

        Set<UUID> windowRunIds = windowRuns.stream().map(TestRun::getId).collect(Collectors.toSet());
        List<TestResult> results = testResultRepository.findAllByWorkspaceId(wsId).stream()
                .filter(r -> r.getTestRunId() != null && windowRunIds.contains(r.getTestRunId()))
                .toList();

        Map<UUID, TestCase> caseMap = testCaseRepository.findAllActiveByWorkspaceId(wsId).stream()
                .collect(Collectors.toMap(TestCase::getId, tc -> tc, (a, b) -> a));

        Map<UUID, Instant> runTimeMap = windowRuns.stream()
                .collect(Collectors.toMap(TestRun::getId,
                        r -> r.getStartedAt() != null ? r.getStartedAt() : r.getCreatedAt(),
                        (a, b) -> a));

        // Group chronological results per test case to compute MTTF
        Map<UUID, List<TestResult>> resultsByCase = new HashMap<>();
        Map<String, long[]> reqStats = new HashMap<>(); // [failedCount, totalCount]

        for (TestResult r : results) {
            if (r.getTestCaseId() != null) {
                resultsByCase.computeIfAbsent(r.getTestCaseId(), k -> new ArrayList<>()).add(r);
                TestCase tc = caseMap.get(r.getTestCaseId());
                if (tc != null && tc.getRequirementKey() != null && !tc.getRequirementKey().isBlank()) {
                    long[] counts = reqStats.computeIfAbsent(tc.getRequirementKey(), k -> new long[2]);
                    counts[1]++;
                    if (r.getStatus() == TestResultStatus.FAILED || r.getStatus() == TestResultStatus.BLOCKED) {
                        counts[0]++;
                    }
                }
            }
        }

        long totalFixMs = 0L;
        int fixedBreakages = 0;
        for (List<TestResult> caseResults : resultsByCase.values()) {
            caseResults.sort(Comparator.comparing(r -> {
                Instant runTs = r.getTestRunId() != null ? runTimeMap.get(r.getTestRunId()) : null;
                return runTs != null ? runTs : r.getCreatedAt();
            }));
            Instant brokenAt = null;
            for (TestResult r : caseResults) {
                Instant ts = r.getTestRunId() != null && runTimeMap.get(r.getTestRunId()) != null
                        ? runTimeMap.get(r.getTestRunId())
                        : r.getCreatedAt();
                if (r.getStatus() == TestResultStatus.FAILED || r.getStatus() == TestResultStatus.BLOCKED) {
                    if (brokenAt == null) {
                        brokenAt = ts;
                    }
                } else if (r.getStatus() == TestResultStatus.PASSED && brokenAt != null && ts != null && !ts.isBefore(brokenAt)) {
                    totalFixMs += ChronoUnit.MILLIS.between(brokenAt, ts);
                    fixedBreakages++;
                    brokenAt = null;
                }
            }
        }

        long avgMttfMs = fixedBreakages > 0 ? totalFixMs / fixedBreakages : 0L;
        double mttfHours = fixedBreakages > 0
                ? Math.round(((double) avgMttfMs / 3_600_000.0) * 100.0) / 100.0
                : 0.0;

        List<RequirementFailureHotspot> topFailing = reqStats.entrySet().stream()
                .filter(e -> e.getValue()[0] > 0)
                .map(e -> RequirementFailureHotspot.builder()
                        .requirementKey(e.getKey())
                        .failedCount(e.getValue()[0])
                        .totalExecutions(e.getValue()[1])
                        .failureRatePct(pct((int) e.getValue()[0], (int) e.getValue()[1]))
                        .build())
                .sorted(Comparator.comparingLong(RequirementFailureHotspot::getFailedCount).reversed())
                .limit(10)
                .toList();

        long avgRunDurationMs = windowRuns.isEmpty() ? 0L : Math.round((double) sumDuration / windowRuns.size());

        return AnalyticsTrendsResponse.builder()
                .days(effectiveDays)
                .totalRuns(windowRuns.size())
                .avgRunDurationMs(avgRunDurationMs)
                .overallPassRatePct(pct((int) sumPassedTests, (int) sumTotalTests))
                .mttfHours(mttfHours)
                .mttfMs(avgMttfMs)
                .resolvedBreakagesCount(fixedBreakages)
                .dailyTrends(dailyTrends)
                .topFailingRequirements(topFailing)
                .build();
    }

    @Transactional(readOnly = true)
    public List<DurationRegressionEntry> detectDurationRegressions(
            UUID workspaceId, UUID organizationId, String scope, UUID repositoryId) {
        TenantScopeHelper.TenantScope tenant = tenantScopeHelper.resolve(workspaceId, organizationId, scope);
        UUID wsId = tenant.effectiveWorkspaceId();

        List<TestRun> runs = repositoryId != null
                ? testRunRepository.findAllByWorkspaceIdAndRepositoryId(wsId, repositoryId)
                : testRunRepository.findAllByWorkspaceId(wsId);

        Map<UUID, TestRun> runById = runs.stream()
                .filter(r -> r.getId() != null)
                .collect(Collectors.toMap(TestRun::getId, r -> r, (a, b) -> a));

        Map<UUID, TestCase> caseMap = testCaseRepository.findAllActiveByWorkspaceId(wsId).stream()
                .collect(Collectors.toMap(TestCase::getId, tc -> tc, (a, b) -> a));

        List<TestResult> results = testResultRepository.findAllByWorkspaceId(wsId).stream()
                .filter(r -> r.getTestCaseId() != null && r.getTestRunId() != null && runById.containsKey(r.getTestRunId()))
                .filter(r -> r.getDurationMs() != null)
                .toList();

        Map<UUID, List<TestResult>> byCase = new HashMap<>();
        for (TestResult r : results) {
            byCase.computeIfAbsent(r.getTestCaseId(), k -> new ArrayList<>()).add(r);
        }

        List<DurationRegressionEntry> regressions = new ArrayList<>();
        for (Map.Entry<UUID, List<TestResult>> entry : byCase.entrySet()) {
            List<TestResult> timeline = entry.getValue();
            if (timeline.size() < 2) {
                continue;
            }
            timeline.sort(Comparator.comparing((TestResult r) -> {
                TestRun run = runById.get(r.getTestRunId());
                Instant ts = run != null && run.getStartedAt() != null ? run.getStartedAt() : r.getCreatedAt();
                return ts;
            }, Comparator.nullsLast(Comparator.naturalOrder())));

            TestResult latest = timeline.get(timeline.size() - 1);
            long latestMs = latest.getDurationMs();
            if (latestMs < 500L) {
                continue;
            }

            List<Long> historicalDurations = timeline.subList(0, timeline.size() - 1).stream()
                    .map(TestResult::getDurationMs)
                    .filter(Objects::nonNull)
                    .sorted()
                    .toList();
            if (historicalDurations.isEmpty()) {
                continue;
            }

            long p95 = computeP95(historicalDurations);
            if (p95 <= 0L) {
                continue;
            }
            double ratio = (double) latestMs / (double) p95;
            if (ratio > 2.5) {
                TestCase tc = caseMap.get(entry.getKey());
                regressions.add(DurationRegressionEntry.builder()
                        .testCaseId(entry.getKey())
                        .testCaseName(tc != null ? tc.getName() : entry.getKey().toString())
                        .classname(tc != null ? tc.getClassname() : null)
                        .latestRunId(latest.getTestRunId())
                        .latestDurationMs(latestMs)
                        .historicalP95Ms(p95)
                        .slowdownRatio(Math.round(ratio * 100.0) / 100.0)
                        .sampleCount(historicalDurations.size())
                        .build());
            }
        }

        regressions.sort(Comparator.comparingDouble(DurationRegressionEntry::getSlowdownRatio).reversed());
        return regressions;
    }

    @Transactional(readOnly = true)
    public TestRetentionPolicy getRetentionPolicy(UUID workspaceId, UUID organizationId, String scope) {
        TenantScopeHelper.TenantScope tenant = tenantScopeHelper.resolve(workspaceId, organizationId, scope);
        return retentionPolicyRepository.findByWorkspaceId(tenant.effectiveWorkspaceId())
                .orElseGet(() -> TestRetentionPolicy.builder()
                        .workspaceId(tenant.effectiveWorkspaceId())
                        .organizationId(tenant.organizationId())
                        .scope(tenant.scope())
                        .retainDays(90)
                        .retainArtifactsDays(30)
                        .updatedAt(Instant.now())
                        .build());
    }

    @Transactional
    public TestRetentionPolicy updateRetentionPolicy(UUID workspaceId, UUID organizationId, String scope,
                                                     Integer retainDays, Integer retainArtifactsDays) {
        TenantScopeHelper.TenantScope tenant = tenantScopeHelper.resolve(workspaceId, organizationId, scope);
        int days = retainDays != null ? Math.max(1, retainDays) : 90;
        int artifactDays = retainArtifactsDays != null ? Math.max(1, retainArtifactsDays) : 30;
        return retentionPolicyRepository.save(TestRetentionPolicy.builder()
                .workspaceId(tenant.effectiveWorkspaceId())
                .organizationId(tenant.organizationId())
                .scope(tenant.scope())
                .retainDays(days)
                .retainArtifactsDays(artifactDays)
                .updatedAt(Instant.now())
                .build());
    }

    private long computeP95(List<Long> sortedValues) {
        int n = sortedValues.size();
        int index = Math.min(n - 1, Math.max(0, (int) Math.ceil(0.95 * n) - 1));
        return sortedValues.get(index);
    }

    private BigDecimal pct(int num, int den) {
        if (den <= 0) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        return BigDecimal.valueOf(num)
                .multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(den), 2, RoundingMode.HALF_UP);
    }
}
