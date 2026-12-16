package com.forgeai.testing.application.service;

import com.forgeai.testing.domain.event.QualityGateEvaluatedEvent;
import com.forgeai.testing.domain.exception.ResourceNotFoundException;
import com.forgeai.testing.domain.model.*;
import com.forgeai.testing.domain.repository.*;
import com.forgeai.testing.infrastructure.outbox.OutboxService;
import lombok.Builder;
import lombok.RequiredArgsConstructor;
import lombok.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class QualityGateService {

    private final QualityGatePolicyRepository policyRepository;
    private final TestRunRepository testRunRepository;
    private final TestResultRepository testResultRepository;
    private final TestCaseQuarantineRepository quarantineRepository;
    private final CoverageReportRepository coverageReportRepository;
    private final TestPlanRepository testPlanRepository;
    private final TestRunComparisonService comparisonService;
    private final OutboxService outboxService;
    private final TenantScopeHelper tenantScopeHelper;
    private final AuditService auditService;

    public record QualityGatePolicyCommand(
            UUID projectId,
            String name,
            BigDecimal minPassRatePct,
            BigDecimal minLineCoveragePct,
            BigDecimal maxCoverageDropPct,
            Boolean failOnNewRegressions,
            Boolean ignoreQuarantinedFlaky,
            Boolean active
    ) {}

    @Value
    @Builder
    public static class RuleViolation {
        String rule;
        String actualValue;
        String thresholdValue;
        String message;
    }

    @Value
    @Builder
    public static class QualityGateEvaluationResponse {
        UUID runId;
        UUID policyId;
        String policyName;
        QualityGateStatus status;
        BigDecimal rawPassRatePct;
        BigDecimal effectivePassRatePct;
        int totalTests;
        int passedTests;
        int effectiveFailedTests;
        int ignoredQuarantinedFailures;
        BigDecimal lineCoveragePct;
        BigDecimal coverageDeltaPct;
        List<RuleViolation> violations;
        Instant evaluatedAt;
    }

    @Transactional
    public QualityGatePolicy createPolicy(UUID workspaceId, UUID organizationId, String scope, QualityGatePolicyCommand command) {
        TenantScopeHelper.TenantScope tenant = tenantScopeHelper.resolve(workspaceId, organizationId, scope);
        if (command == null || command.name() == null || command.name().isBlank()) {
            throw new IllegalArgumentException("Quality gate policy name is required");
        }
        Instant now = Instant.now();
        QualityGatePolicy policy = QualityGatePolicy.builder()
                .workspaceId(tenant.effectiveWorkspaceId())
                .organizationId(tenant.organizationId())
                .scope(tenant.scope())
                .projectId(command.projectId())
                .name(command.name().trim())
                .minPassRatePct(command.minPassRatePct())
                .minLineCoveragePct(command.minLineCoveragePct())
                .maxCoverageDropPct(command.maxCoverageDropPct())
                .failOnNewRegressions(command.failOnNewRegressions() != null ? command.failOnNewRegressions() : true)
                .ignoreQuarantinedFlaky(command.ignoreQuarantinedFlaky() != null ? command.ignoreQuarantinedFlaky() : true)
                .active(command.active() != null ? command.active() : true)
                .createdAt(now)
                .updatedAt(now)
                .build();

        QualityGatePolicy saved = policyRepository.save(policy);
        auditService.recordEvent(
                tenant.organizationId(),
                tenant.actorUserId(),
                "testing.quality_gate.created",
                "QUALITY_GATE_POLICY",
                saved.getId().toString(),
                "CREATE_QUALITY_GATE",
                "SUCCESS",
                Map.of("name", saved.getName())
        );
        return saved;
    }

    @Transactional(readOnly = true)
    public List<QualityGatePolicy> listPolicies(UUID workspaceId, UUID organizationId, String scope, UUID projectId) {
        TenantScopeHelper.TenantScope tenant = tenantScopeHelper.resolve(workspaceId, organizationId, scope);
        List<QualityGatePolicy> policies = policyRepository.findAllByWorkspaceId(tenant.effectiveWorkspaceId());
        if (projectId == null) {
            return policies;
        }
        return policies.stream()
                .filter(p -> p.getProjectId() == null || projectId.equals(p.getProjectId()))
                .toList();
    }

    @Transactional
    public QualityGatePolicy updatePolicy(UUID workspaceId, UUID organizationId, String scope,
                                          UUID gateId, QualityGatePolicyCommand command) {
        TenantScopeHelper.TenantScope tenant = tenantScopeHelper.resolve(workspaceId, organizationId, scope);
        QualityGatePolicy existing = policyRepository.findByIdAndWorkspaceId(gateId, tenant.effectiveWorkspaceId())
                .orElseThrow(() -> new ResourceNotFoundException("Quality gate policy not found: " + gateId));

        if (command.projectId() != null) existing.setProjectId(command.projectId());
        if (command.name() != null && !command.name().isBlank()) existing.setName(command.name().trim());
        if (command.minPassRatePct() != null) existing.setMinPassRatePct(command.minPassRatePct());
        if (command.minLineCoveragePct() != null) existing.setMinLineCoveragePct(command.minLineCoveragePct());
        if (command.maxCoverageDropPct() != null) existing.setMaxCoverageDropPct(command.maxCoverageDropPct());
        if (command.failOnNewRegressions() != null) existing.setFailOnNewRegressions(command.failOnNewRegressions());
        if (command.ignoreQuarantinedFlaky() != null) existing.setIgnoreQuarantinedFlaky(command.ignoreQuarantinedFlaky());
        if (command.active() != null) existing.setActive(command.active());

        QualityGatePolicy saved = policyRepository.save(existing);
        auditService.recordEvent(
                tenant.organizationId(),
                tenant.actorUserId(),
                "testing.quality_gate.updated",
                "QUALITY_GATE_POLICY",
                saved.getId().toString(),
                "UPDATE_QUALITY_GATE",
                "SUCCESS",
                Map.of("name", saved.getName(), "active", saved.isActive())
        );
        return saved;
    }

    @Transactional
    public QualityGateEvaluationResponse evaluateTestRun(UUID workspaceId, UUID organizationId, String scope,
                                                         UUID runId, UUID explicitPolicyId, UUID explicitBaselineRunId) {
        TenantScopeHelper.TenantScope tenant = tenantScopeHelper.resolve(workspaceId, organizationId, scope);
        UUID wsId = tenant.effectiveWorkspaceId();

        TestRun run = testRunRepository.findByIdAndWorkspaceId(runId, wsId)
                .orElseThrow(() -> new ResourceNotFoundException("Test run not found: " + runId));

        QualityGatePolicy policy = resolvePolicyForRun(wsId, run, explicitPolicyId);
        List<TestResult> results = testResultRepository.findAllByWorkspaceIdAndTestRunId(wsId, runId);

        Instant now = Instant.now();
        Set<UUID> quarantinedCaseIds = quarantineRepository.findAllActiveByWorkspaceId(wsId).stream()
                .filter(q -> q.isCurrentlyActive(now))
                .map(TestCaseQuarantine::getTestCaseId)
                .collect(Collectors.toSet());

        int passed = 0;
        int rawFailed = 0;
        int effectiveFailed = 0;
        int ignoredQuarantined = 0;
        int skipped = 0;

        for (TestResult r : results) {
            if (r.getStatus() == TestResultStatus.PASSED) {
                passed++;
            } else if (r.getStatus() == TestResultStatus.FAILED || r.getStatus() == TestResultStatus.BLOCKED) {
                rawFailed++;
                if (policy.isIgnoreQuarantinedFlaky() && r.getTestCaseId() != null && quarantinedCaseIds.contains(r.getTestCaseId())) {
                    ignoredQuarantined++;
                } else {
                    effectiveFailed++;
                }
            } else {
                skipped++;
            }
        }

        // Fall back to summary counts on TestRun if raw results were pruned/not persisted
        int totalTests = results.isEmpty() ? (run.getTotalTests() != null ? run.getTotalTests() : 0) : results.size();
        if (results.isEmpty() && run.getTotalTests() != null && run.getTotalTests() > 0) {
            passed = run.getPassedTests() != null ? run.getPassedTests() : 0;
            rawFailed = run.getFailedTests() != null ? run.getFailedTests() : 0;
            effectiveFailed = rawFailed;
            skipped = run.getSkippedTests() != null ? run.getSkippedTests() : 0;
        }

        BigDecimal rawPassRatePct = computePassRate(passed, rawFailed, skipped);
        BigDecimal effectivePassRatePct = computePassRate(passed, effectiveFailed, skipped);

        Optional<CoverageReport> currentCovOpt = coverageReportRepository.findLatestByWorkspaceIdAndTestRunId(wsId, runId);
        BigDecimal currentLineCov = currentCovOpt.map(CoverageReport::getLineCoveragePct).orElse(null);

        BigDecimal coverageDeltaPct = null;
        if (currentCovOpt.isPresent()) {
            CoverageReport curr = currentCovOpt.get();
            List<CoverageReport> repoCoverages = coverageReportRepository
                    .findAllByWorkspaceIdAndRepositoryIdOrderByCreatedAtDesc(wsId, run.getRepositoryId());
            Optional<CoverageReport> previousCovOpt = repoCoverages.stream()
                    .filter(c -> !c.getTestRunId().equals(runId))
                    .filter(c -> c.getCreatedAt() == null || curr.getCreatedAt() == null
                            || !c.getCreatedAt().isAfter(curr.getCreatedAt()))
                    .findFirst();
            if (previousCovOpt.isPresent() && previousCovOpt.get().getLineCoveragePct() != null && currentLineCov != null) {
                coverageDeltaPct = currentLineCov.subtract(previousCovOpt.get().getLineCoveragePct());
            }
        }

        List<RuleViolation> violations = new ArrayList<>();

        if (policy.getMinPassRatePct() != null) {
            if (effectivePassRatePct.compareTo(policy.getMinPassRatePct()) < 0) {
                violations.add(RuleViolation.builder()
                        .rule("MIN_PASS_RATE_PCT")
                        .actualValue(effectivePassRatePct.toPlainString() + "%")
                        .thresholdValue(policy.getMinPassRatePct().toPlainString() + "%")
                        .message("Effective pass rate " + effectivePassRatePct + "% is below required minimum "
                                + policy.getMinPassRatePct() + "%")
                        .build());
            }
        } else if (effectiveFailed > 0) {
            // Default safety policy when no explicit policy row exists: non-quarantined failures fail gate
            violations.add(RuleViolation.builder()
                    .rule("ZERO_FAILURES_DEFAULT")
                    .actualValue(String.valueOf(effectiveFailed))
                    .thresholdValue("0")
                    .message(effectiveFailed + " non-quarantined failing test(s) detected.")
                    .build());
        }

        if (policy.getMinLineCoveragePct() != null) {
            if (currentLineCov == null || currentLineCov.compareTo(policy.getMinLineCoveragePct()) < 0) {
                violations.add(RuleViolation.builder()
                        .rule("MIN_LINE_COVERAGE_PCT")
                        .actualValue(currentLineCov != null ? currentLineCov.toPlainString() + "%" : "NONE")
                        .thresholdValue(policy.getMinLineCoveragePct().toPlainString() + "%")
                        .message(currentLineCov == null
                                ? "Required coverage report missing for this test run."
                                : "Line coverage " + currentLineCov + "% is below required minimum "
                                + policy.getMinLineCoveragePct() + "%")
                        .build());
            }
        }

        if (policy.getMaxCoverageDropPct() != null && coverageDeltaPct != null) {
            BigDecimal drop = coverageDeltaPct.negate();
            if (drop.compareTo(policy.getMaxCoverageDropPct()) > 0) {
                violations.add(RuleViolation.builder()
                        .rule("MAX_COVERAGE_DROP_PCT")
                        .actualValue(drop.toPlainString() + "% drop")
                        .thresholdValue(policy.getMaxCoverageDropPct().toPlainString() + "% max drop")
                        .message("Line coverage dropped by " + drop + "%, exceeding allowed drop "
                                + policy.getMaxCoverageDropPct() + "%")
                        .build());
            }
        }

        if (policy.isFailOnNewRegressions()) {
            UUID baselineId = resolveBaselineRunId(wsId, run, explicitBaselineRunId);
            if (baselineId != null) {
                TestRunComparisonService.RunComparisonResponse diff = comparisonService.compareRuns(
                        wsId, tenant.organizationId(), tenant.scope(), runId, baselineId);
                long nonQuarantinedRegressions = diff.getNewFailures().stream()
                        .filter(d -> !(policy.isIgnoreQuarantinedFlaky() && (d.isQuarantined() || d.isFlaky())))
                        .count();
                if (nonQuarantinedRegressions > 0) {
                    violations.add(RuleViolation.builder()
                            .rule("NO_NEW_REGRESSIONS")
                            .actualValue(String.valueOf(nonQuarantinedRegressions))
                            .thresholdValue("0")
                            .message(nonQuarantinedRegressions + " new test regression(s) compared to baseline run.")
                            .build());
                }
            }
        }

        QualityGateStatus status = violations.isEmpty() ? QualityGateStatus.PASSED : QualityGateStatus.FAILED;

        outboxService.publish(QualityGateEvaluatedEvent.builder()
                        .testRunId(runId)
                        .workspaceId(wsId)
                        .organizationId(tenant.organizationId())
                        .scope(tenant.scope())
                        .policyId(policy.getId())
                        .policyName(policy.getName())
                        .status(status)
                        .effectivePassRatePct(effectivePassRatePct)
                        .lineCoveragePct(currentLineCov)
                        .violationCount(violations.size())
                        .timestamp(now)
                        .build(),
                "quality-gate-" + runId);

        return QualityGateEvaluationResponse.builder()
                .runId(runId)
                .policyId(policy.getId())
                .policyName(policy.getName())
                .status(status)
                .rawPassRatePct(rawPassRatePct)
                .effectivePassRatePct(effectivePassRatePct)
                .totalTests(totalTests)
                .passedTests(passed)
                .effectiveFailedTests(effectiveFailed)
                .ignoredQuarantinedFailures(ignoredQuarantined)
                .lineCoveragePct(currentLineCov)
                .coverageDeltaPct(coverageDeltaPct)
                .violations(violations)
                .evaluatedAt(now)
                .build();
    }

    private QualityGatePolicy resolvePolicyForRun(UUID wsId, TestRun run, UUID explicitPolicyId) {
        if (explicitPolicyId != null) {
            return policyRepository.findByIdAndWorkspaceId(explicitPolicyId, wsId)
                    .orElseThrow(() -> new ResourceNotFoundException("Quality gate policy not found: " + explicitPolicyId));
        }

        UUID projectId = null;
        if (run.getTestPlanId() != null) {
            projectId = testPlanRepository.findByIdAndWorkspaceIdAndDeletedAtIsNull(run.getTestPlanId(), wsId)
                    .map(TestPlan::getProjectId)
                    .orElse(null);
        }

        List<QualityGatePolicy> activePolicies = policyRepository.findAllActiveByWorkspaceId(wsId);
        if (projectId != null) {
            UUID targetProject = projectId;
            Optional<QualityGatePolicy> projectMatch = activePolicies.stream()
                    .filter(p -> targetProject.equals(p.getProjectId()))
                    .findFirst();
            if (projectMatch.isPresent()) {
                return projectMatch.get();
            }
        }
        return activePolicies.stream()
                .filter(p -> p.getProjectId() == null)
                .findFirst()
                .orElseGet(() -> activePolicies.stream().findFirst().orElse(QualityGatePolicy.builder()
                        .workspaceId(wsId)
                        .name("Default Workspace Gate")
                        .failOnNewRegressions(true)
                        .ignoreQuarantinedFlaky(true)
                        .active(true)
                        .build()));
    }

    private UUID resolveBaselineRunId(UUID wsId, TestRun currentRun, UUID explicitBaselineRunId) {
        if (explicitBaselineRunId != null) {
            return explicitBaselineRunId;
        }
        return testRunRepository.findAllByWorkspaceIdAndRepositoryId(wsId, currentRun.getRepositoryId()).stream()
                .filter(r -> !r.getId().equals(currentRun.getId()))
                .filter(r -> r.getStatus() == TestRunStatus.PASSED || r.getStatus() == TestRunStatus.FAILED)
                .filter(r -> r.getStartedAt() == null || currentRun.getStartedAt() == null
                        || r.getStartedAt().isBefore(currentRun.getStartedAt()))
                .max(Comparator.comparing(TestRun::getStartedAt, Comparator.nullsLast(Comparator.naturalOrder())))
                .map(TestRun::getId)
                .orElse(null);
    }

    private BigDecimal computePassRate(int passed, int failed, int skipped) {
        int executed = passed + failed;
        if (executed == 0) {
            return skipped > 0
                    ? BigDecimal.valueOf(100).setScale(2, RoundingMode.HALF_UP)
                    : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        return BigDecimal.valueOf(passed)
                .multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(executed), 2, RoundingMode.HALF_UP);
    }
}
