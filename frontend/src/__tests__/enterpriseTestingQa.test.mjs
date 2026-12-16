import test from "node:test";
import assert from "node:assert/strict";
import {
  applyQuarantineToggleState,
  evaluateQualityGateDisplay,
  filterFlakyTests,
  groupRunComparisonDiff,
  splitSseFrames,
} from "../lib/testing-qa-helpers.ts";

test("Quality Gate Display formats PASSED, coverage delta, and quarantined exemptions", () => {
  const display = evaluateQualityGateDisplay({
    runId: "run-1",
    policyName: "Prod Gate",
    status: "PASSED",
    rawPassRatePct: 92.5,
    effectivePassRatePct: 100.0,
    totalTests: 40,
    passedTests: 37,
    effectiveFailedTests: 0,
    ignoredQuarantinedFailures: 3,
    lineCoveragePct: 88.4,
    coverageDeltaPct: 1.25,
    violations: [],
    evaluatedAt: "2026-12-16T00:00:00Z",
  });

  assert.equal(display.statusLabel, "PASSED");
  assert.equal(display.badgeVariant, "success");
  assert.equal(display.effectivePassRateLabel, "100.0%");
  assert.equal(display.rawPassRateLabel, "92.5%");
  assert.equal(display.coverageLabel, "88.4%");
  assert.equal(display.coverageDeltaLabel, "+1.25%");
  assert.equal(display.quarantinedIgnoredCount, 3);
});

test("Quality Gate Display surfaces FAILED violation headline and negative coverage delta", () => {
  const display = evaluateQualityGateDisplay({
    runId: "run-2",
    policyName: "Strict Release Gate",
    status: "FAILED",
    rawPassRatePct: 80.0,
    effectivePassRatePct: 80.0,
    totalTests: 10,
    passedTests: 8,
    effectiveFailedTests: 2,
    ignoredQuarantinedFailures: 0,
    lineCoveragePct: 71.0,
    coverageDeltaPct: -4.5,
    violations: [
      {
        rule: "MIN_LINE_COVERAGE_PCT",
        actualValue: "71.0%",
        thresholdValue: "80.0%",
        message: "Line coverage 71.0% is below required minimum 80.0%",
      },
    ],
    evaluatedAt: "2026-12-16T00:00:00Z",
  });

  assert.equal(display.statusLabel, "FAILED");
  assert.equal(display.badgeVariant, "destructive");
  assert.equal(display.coverageDeltaLabel, "-4.50%");
  assert.equal(display.violationsCount, 1);
  assert.match(display.headline, /below required minimum/);
});

test("Run Diff grouping isolates blocking vs quarantined regressions and filters by query", () => {
  const comparison = {
    runId: "run-new",
    baselineRunId: "run-old",
    summary: {
      newFailuresCount: 2,
      existingFailuresCount: 1,
      newlyFixedCount: 1,
      flakyCount: 1,
      addedOrRemovedCount: 1,
      failureClustersCount: 1,
    },
    newFailures: [
      {
        testCaseId: "tc-1",
        testCaseName: "testCheckoutCard",
        classname: "CheckoutTest",
        requirementKey: "REQ-101",
        category: "NEW_FAILURES",
        changeType: "MODIFIED",
        baselineStatus: "PASSED",
        currentStatus: "FAILED",
        flaky: false,
        quarantined: false,
        errorMessage: "NPE in payment",
      },
      {
        testCaseId: "tc-2",
        testCaseName: "testFlakyPromo",
        classname: "PromoTest",
        category: "NEW_FAILURES",
        changeType: "MODIFIED",
        baselineStatus: "PASSED",
        currentStatus: "FAILED",
        flaky: false,
        quarantined: true,
        errorMessage: "Timeout",
      },
    ],
    existingFailures: [
      {
        testCaseId: "tc-3",
        testCaseName: "testLegacyTax",
        category: "EXISTING_FAILURES",
        changeType: "MODIFIED",
        flaky: false,
        quarantined: false,
      },
    ],
    newlyFixed: [
      {
        testCaseId: "tc-4",
        testCaseName: "testLoginJwt",
        category: "NEWLY_FIXED",
        changeType: "MODIFIED",
        flaky: false,
        quarantined: false,
      },
    ],
    flaky: [
      {
        testCaseId: "tc-5",
        testCaseName: "testSocketRetry",
        category: "FLAKY",
        changeType: "MODIFIED",
        flaky: true,
        quarantined: false,
      },
    ],
    addedOrRemoved: [
      {
        testCaseId: "tc-6",
        testCaseName: "testNewFeature",
        category: "ADDED_OR_REMOVED",
        changeType: "ADDED",
        flaky: false,
        quarantined: false,
      },
    ],
    failureClusters: [],
  };

  const full = groupRunComparisonDiff(comparison);
  assert.equal(full.blockingRegressionsCount, 1);
  assert.equal(full.quarantinedRegressionsCount, 1);
  assert.equal(full.totalChangedCount, 6);

  const filtered = groupRunComparisonDiff(comparison, { query: "REQ-101" });
  assert.equal(filtered.newFailures.length, 1);
  assert.equal(filtered.newlyFixed.length, 0);
});

test("Flaky Quarantine UI state toggles cleanly and respects hideQuarantined filter", () => {
  const initial = [
    {
      testCaseId: "tc-a",
      testCaseName: "testNetworkRace",
      totalRunsEvaluated: 10,
      flipCount: 4,
      flipRate: 0.44,
      quarantined: false,
    },
    {
      testCaseId: "tc-b",
      testCaseName: "testStableUnit",
      totalRunsEvaluated: 10,
      flipCount: 2,
      flipRate: 0.22,
      quarantined: false,
    },
  ];

  const quarantined = applyQuarantineToggleState(initial, "tc-a", true, "Upstream DNS flake");
  assert.equal(quarantined[0].quarantined, true);
  assert.equal(quarantined[0].quarantineReason, "Upstream DNS flake");

  const activeOnly = filterFlakyTests(quarantined, { hideQuarantined: true });
  assert.equal(activeOnly.length, 1);
  assert.equal(activeOnly[0].testCaseId, "tc-b");

  const unquarantined = applyQuarantineToggleState(quarantined, "tc-a", false, null);
  assert.equal(unquarantined[0].quarantined, false);
  assert.equal(unquarantined[0].quarantineReason, null);
});

test("SSE frame splitter handles both CRLF and LF delimiters", () => {
  const raw = "event: CONNECTED\r\ndata: {\"ok\":true}\r\n\r\nevent: RUN_COMPLETED\ndata: {\"status\":\"PASSED\"}\n\npartial";
  const { frames, remainder } = splitSseFrames(raw);
  assert.equal(frames.length, 2);
  assert.equal(remainder, "partial");
});
