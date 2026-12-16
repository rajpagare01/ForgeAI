import {
  FlakyTestSummary,
  QualityGateEvaluation,
  TestRunComparison,
  TestRunComparisonEntry,
} from "@/types";

export interface QualityGateDisplaySummary {
  statusLabel: "PASSED" | "FAILED" | "UNCONFIGURED";
  badgeVariant: "success" | "destructive" | "neutral";
  rawPassRateLabel: string;
  effectivePassRateLabel: string;
  coverageLabel: string;
  coverageDeltaLabel: string;
  quarantinedIgnoredCount: number;
  violationsCount: number;
  headline: string;
}

export function evaluateQualityGateDisplay(
  evaluation: QualityGateEvaluation | null | undefined
): QualityGateDisplaySummary {
  if (!evaluation) {
    return {
      statusLabel: "UNCONFIGURED",
      badgeVariant: "neutral",
      rawPassRateLabel: "—",
      effectivePassRateLabel: "—",
      coverageLabel: "No Coverage",
      coverageDeltaLabel: "—",
      quarantinedIgnoredCount: 0,
      violationsCount: 0,
      headline: "Select a run or configure a quality gate policy to evaluate release readiness.",
    };
  }

  const passed = evaluation.status === "PASSED";
  const cov =
    evaluation.lineCoveragePct !== null && evaluation.lineCoveragePct !== undefined
      ? `${Number(evaluation.lineCoveragePct).toFixed(1)}%`
      : "No Coverage";
  const deltaNum =
    evaluation.coverageDeltaPct !== null && evaluation.coverageDeltaPct !== undefined
      ? Number(evaluation.coverageDeltaPct)
      : null;
  const deltaLabel =
    deltaNum === null
      ? "—"
      : `${deltaNum >= 0 ? "+" : ""}${deltaNum.toFixed(2)}%`;

  const violations = evaluation.violations ?? [];
  const headline = passed
    ? `${evaluation.policyName}: Gate passed with ${Number(evaluation.effectivePassRatePct).toFixed(1)}% effective pass rate.`
    : violations[0]?.message || `${evaluation.policyName}: Gate failed with ${violations.length} violation(s).`;

  return {
    statusLabel: evaluation.status,
    badgeVariant: passed ? "success" : "destructive",
    rawPassRateLabel: `${Number(evaluation.rawPassRatePct ?? 0).toFixed(1)}%`,
    effectivePassRateLabel: `${Number(evaluation.effectivePassRatePct ?? 0).toFixed(1)}%`,
    coverageLabel: cov,
    coverageDeltaLabel: deltaLabel,
    quarantinedIgnoredCount: evaluation.ignoredQuarantinedFailures ?? 0,
    violationsCount: violations.length,
    headline,
  };
}

export interface GroupedRunDiff {
  newFailures: TestRunComparisonEntry[];
  existingFailures: TestRunComparisonEntry[];
  newlyFixed: TestRunComparisonEntry[];
  flaky: TestRunComparisonEntry[];
  addedOrRemoved: TestRunComparisonEntry[];
  blockingRegressionsCount: number;
  quarantinedRegressionsCount: number;
  totalChangedCount: number;
}

export function groupRunComparisonDiff(
  comparison: TestRunComparison | null | undefined,
  options?: { excludeQuarantinedFromBlocking?: boolean; query?: string }
): GroupedRunDiff {
  const empty: GroupedRunDiff = {
    newFailures: [],
    existingFailures: [],
    newlyFixed: [],
    flaky: [],
    addedOrRemoved: [],
    blockingRegressionsCount: 0,
    quarantinedRegressionsCount: 0,
    totalChangedCount: 0,
  };
  if (!comparison) return empty;

  const lowerQ = options?.query?.trim().toLowerCase() || "";
  const matches = (entry: TestRunComparisonEntry) =>
    !lowerQ ||
    entry.testCaseName.toLowerCase().includes(lowerQ) ||
    (entry.classname || "").toLowerCase().includes(lowerQ) ||
    (entry.requirementKey || "").toLowerCase().includes(lowerQ) ||
    (entry.errorMessage || "").toLowerCase().includes(lowerQ);

  const newFailures = (comparison.newFailures ?? []).filter(matches);
  const existingFailures = (comparison.existingFailures ?? []).filter(matches);
  const newlyFixed = (comparison.newlyFixed ?? []).filter(matches);
  const flaky = (comparison.flaky ?? []).filter(matches);
  const addedOrRemoved = (comparison.addedOrRemoved ?? []).filter(matches);

  const excludeQ = options?.excludeQuarantinedFromBlocking ?? true;
  const quarantinedRegressionsCount = newFailures.filter((e) => e.quarantined).length;
  const blockingRegressionsCount = excludeQ
    ? newFailures.filter((e) => !e.quarantined).length
    : newFailures.length;

  return {
    newFailures,
    existingFailures,
    newlyFixed,
    flaky,
    addedOrRemoved,
    blockingRegressionsCount,
    quarantinedRegressionsCount,
    totalChangedCount:
      newFailures.length +
      existingFailures.length +
      newlyFixed.length +
      flaky.length +
      addedOrRemoved.length,
  };
}

export function applyQuarantineToggleState(
  flakyTests: FlakyTestSummary[],
  testCaseId: string,
  quarantined: boolean,
  reason?: string | null
): FlakyTestSummary[] {
  return flakyTests.map((item) =>
    item.testCaseId === testCaseId
      ? {
          ...item,
          quarantined,
          quarantineReason: quarantined ? reason || item.quarantineReason || null : null,
        }
      : item
  );
}

export function filterFlakyTests(
  flakyTests: FlakyTestSummary[],
  filters?: { search?: string; hideQuarantined?: boolean }
): FlakyTestSummary[] {
  const q = filters?.search?.trim().toLowerCase() || "";
  return flakyTests.filter((item) => {
    if (filters?.hideQuarantined && item.quarantined) return false;
    if (!q) return true;
    return (
      item.testCaseName.toLowerCase().includes(q) ||
      (item.classname || "").toLowerCase().includes(q) ||
      (item.requirementKey || "").toLowerCase().includes(q)
    );
  });
}

export function splitSseFrames(buffer: string): { frames: string[]; remainder: string } {
  const parts = buffer.split(/\r?\n\r?\n/);
  const remainder = parts.pop() ?? "";
  return { frames: parts, remainder };
}
