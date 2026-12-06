import { formatDate } from "./utils";

export type TruthfulTestRunStatus =
  | "PASSED"
  | "FAILED"
  | "RUNNING"
  | "QUEUED"
  | "CANCELLED"
  | "SKIPPED"
  | "NEUTRAL"
  | "UNVERIFIED";

export interface SortableTestRunLike {
  id?: string;
  repositoryId?: string;
  status?: string;
  conclusion?: string | null;
  githubRunStatus?: string | null;
  failedCount?: number;
  failedTests?: number;
  runStartedAt?: string | null;
  startedAt?: string | null;
  createdAt?: string | null;
  runTimestamp?: string | null;
  runNumber?: number | null;
  workflowRunId?: number | null;
}

/**
 * Maps raw API/webhook test run status and conclusion truthfully into domain UI states.
 * Preserves CANCELLED, SKIPPED, NEUTRAL, and UNVERIFIED rather than treating missing or
 * non-success completed runs as PASSED.
 */
export function mapApiTestRunStatus(raw: {
  status?: string | null;
  conclusion?: string | null;
  githubRunStatus?: string | null;
  failedTests?: number | null;
  failedCount?: number | null;
}): TruthfulTestRunStatus {
  const statusUpper = String(raw?.status || "").trim().toUpperCase();
  const conclusionLower = String(raw?.conclusion || "").trim().toLowerCase();
  const ghStatusLower = String(raw?.githubRunStatus || "").trim().toLowerCase();
  const failed = raw?.failedTests ?? raw?.failedCount ?? 0;

  if (
    failed > 0 ||
    statusUpper === "FAILED" ||
    statusUpper === "FAILURE" ||
    conclusionLower === "failure" ||
    conclusionLower === "timed_out" ||
    conclusionLower === "action_required" ||
    conclusionLower === "startup_failure"
  ) {
    return "FAILED";
  }
  if (
    statusUpper === "CANCELLED" ||
    statusUpper === "CANCELED" ||
    conclusionLower === "cancelled" ||
    conclusionLower === "canceled"
  ) {
    return "CANCELLED";
  }
  if (statusUpper === "SKIPPED" || conclusionLower === "skipped") {
    return "SKIPPED";
  }
  if (statusUpper === "NEUTRAL" || conclusionLower === "neutral") {
    return "NEUTRAL";
  }
  if (statusUpper === "UNVERIFIED") {
    return "UNVERIFIED";
  }
  if (
    statusUpper === "RUNNING" ||
    statusUpper === "IN_PROGRESS" ||
    ghStatusLower === "in_progress"
  ) {
    return "RUNNING";
  }
  if (
    statusUpper === "QUEUED" ||
    ghStatusLower === "queued" ||
    ghStatusLower === "waiting" ||
    ghStatusLower === "pending"
  ) {
    return "QUEUED";
  }
  if (conclusionLower === "success") {
    return "PASSED";
  }
  if (statusUpper === "PASSED") {
    // Only trust PASSED when conclusion is absent (e.g. direct JUnit run) or explicitly "success"
    if (!conclusionLower || conclusionLower === "success") {
      return "PASSED";
    }
    return "UNVERIFIED";
  }
  if (statusUpper === "COMPLETED" || ghStatusLower === "completed") {
    return "UNVERIFIED";
  }
  return "UNVERIFIED";
}

/**
 * Formats the stable display identifier for a test run across strips, tables, modals,
 * traceability spines, and AI insights — preferring GitHub runNumber when available.
 */
export function formatTestRunDisplayNumber(run?: {
  runNumber?: number | null;
  workflowRunId?: number | null;
  id?: string | null;
} | null): string {
  if (!run) return "N/A";
  if (typeof run.runNumber === "number" && Number.isFinite(run.runNumber) && run.runNumber > 0) {
    return `#${run.runNumber}`;
  }
  if (typeof run.workflowRunId === "number" && Number.isFinite(run.workflowRunId)) {
    const raw = String(run.workflowRunId);
    return raw.length > 8 ? `WF-${raw.slice(-6)}` : `WF-${raw}`;
  }
  if (run.id) {
    return run.id.length > 12 ? `${run.id.substring(0, 8)}...` : run.id;
  }
  return "N/A";
}

/**
 * Preserves the active repository filter while repository metadata is still loading;
 * only resets to "ALL" once repositories have loaded and confirmed the selection does not exist.
 */
export function reconcileSelectedRepoFilter(
  currentFilter: string,
  repositories: Array<{ id: string }>,
  repositoriesLoaded: boolean
): string {
  if (!currentFilter || currentFilter === "ALL") {
    return "ALL";
  }
  if (!repositoriesLoaded) {
    return currentFilter;
  }
  return repositories.some((r) => r.id === currentFilter) ? currentFilter : "ALL";
}

/**
 * Resolves the authoritative "Most Recent First" timestamp representing when the CI test run started.
 * Prefers GitHub Actions runStartedAt / startedAt, falling back to createdAt when absent.
 * Never substitutes current browser wall-clock time for missing dates.
 */
export function resolveTestRunTimestamp(run: SortableTestRunLike): string | null {
  const candidates = [run.runTimestamp, run.runStartedAt, run.startedAt, run.createdAt];
  for (const candidate of candidates) {
    if (typeof candidate === "string" && candidate.trim().length > 0) {
      return candidate.trim();
    }
  }
  return null;
}

/**
 * Parses an ISO/date timestamp string to epoch milliseconds, returning null when missing or invalid.
 */
export function parseValidTimestampMs(timestamp?: string | null): number | null {
  if (!timestamp || typeof timestamp !== "string" || !timestamp.trim()) {
    return null;
  }
  const ms = Date.parse(timestamp.trim());
  return Number.isFinite(ms) ? ms : null;
}

/**
 * Formats the CI run timestamp consistently with ordering, returning "Unknown date"
 * when the timestamp is missing or invalid instead of "Invalid Date" or current time.
 */
export function formatTestRunTimestamp(timestamp?: string | null): string {
  const ms = parseValidTimestampMs(timestamp);
  if (ms === null) {
    return "Unknown date";
  }
  return formatDate(timestamp);
}

/**
 * Comparator ordering runs Most Recent First with:
 * 1) Valid timestamps ordered descending
 * 2) Missing or invalid timestamps always placed last
 * 3) Deterministic tie-breaking by runNumber desc, workflowRunId desc, then id asc
 */
export function compareTestRunsMostRecentFirst(a: SortableTestRunLike, b: SortableTestRunLike): number {
  const msA = parseValidTimestampMs(resolveTestRunTimestamp(a));
  const msB = parseValidTimestampMs(resolveTestRunTimestamp(b));

  if (msA === null && msB !== null) return 1;
  if (msA !== null && msB === null) return -1;
  if (msA !== null && msB !== null && msA !== msB) {
    return msB - msA;
  }

  const runNumA = typeof a.runNumber === "number" && Number.isFinite(a.runNumber) ? a.runNumber : null;
  const runNumB = typeof b.runNumber === "number" && Number.isFinite(b.runNumber) ? b.runNumber : null;
  if (runNumA !== null && runNumB !== null && runNumA !== runNumB) {
    return runNumB - runNumA;
  }
  if (runNumA === null && runNumB !== null) return 1;
  if (runNumA !== null && runNumB === null) return -1;

  const wfA = typeof a.workflowRunId === "number" && Number.isFinite(a.workflowRunId) ? a.workflowRunId : null;
  const wfB = typeof b.workflowRunId === "number" && Number.isFinite(b.workflowRunId) ? b.workflowRunId : null;
  if (wfA !== null && wfB !== null && wfA !== wfB) {
    return wfB - wfA;
  }
  if (wfA === null && wfB !== null) return 1;
  if (wfA !== null && wfB === null) return -1;

  return String(a.id || "").localeCompare(String(b.id || ""));
}

/**
 * Produces the single ordered, repository-filtered test-run collection used consistently
 * across the history timeline strip, runs table, and five-run regression health indicator.
 */
export function orderAndFilterTestRuns<T extends SortableTestRunLike>(
  runs: T[],
  selectedRepoFilter: string
): T[] {
  const filtered =
    !selectedRepoFilter || selectedRepoFilter === "ALL"
      ? runs
      : runs.filter((r) => r.repositoryId === selectedRepoFilter);

  return [...filtered].sort(compareTestRunsMostRecentFirst);
}

/**
 * Evaluates recent health over the 5 most recent ordered runs.
 */
export function hasRecentTestRunFailures<T extends SortableTestRunLike>(orderedFilteredRuns: T[]): boolean {
  return orderedFilteredRuns.slice(0, 5).some((r) => r.status === "FAILED");
}

export type TestRunBannerState =
  | "NO_RUNS"
  | "REGRESSIONS"
  | "CANCELLED_OR_UNVERIFIED"
  | "PENDING"
  | "ALL_GREEN";

export interface TestRunMetricsSummary {
  totalRuns: number;
  passedRuns: number;
  failedRuns: number;
  verifiedRuns: number;
  cancelledRuns: number;
  unverifiedOrSkippedRuns: number;
  runningOrQueuedRuns: number;
  passRatePercent: number | null;
  passRateDisplay: string;
  meanDurationFormatted: string;
  hasRecentFailures: boolean;
  bannerState: TestRunBannerState;
  bannerLabel: string;
}

/**
 * Computes pass rate strictly from completed verified runs (PASSED / FAILED)
 * and evaluates the CI health status banner without false 100.0% / "All Suites Green"
 * claims on empty, pending, cancelled, skipped, or unverified histories.
 */
export function computeTestRunMetricsSummary<T extends SortableTestRunLike & { durationMs?: number }>(
  orderedFilteredRuns: T[]
): TestRunMetricsSummary {
  const totalRuns = orderedFilteredRuns.length;
  const passedRuns = orderedFilteredRuns.filter((r) => r.status === "PASSED").length;
  const failedRuns = orderedFilteredRuns.filter((r) => r.status === "FAILED").length;
  const cancelledRuns = orderedFilteredRuns.filter((r) => r.status === "CANCELLED").length;
  const unverifiedOrSkippedRuns = orderedFilteredRuns.filter(
    (r) => r.status === "SKIPPED" || r.status === "NEUTRAL" || r.status === "UNVERIFIED"
  ).length;
  const runningOrQueuedRuns = orderedFilteredRuns.filter(
    (r) => r.status === "RUNNING" || r.status === "QUEUED"
  ).length;

  const verifiedRuns = passedRuns + failedRuns;
  const passRatePercent =
    verifiedRuns > 0 ? Number(((passedRuns / verifiedRuns) * 100).toFixed(1)) : null;
  const passRateDisplay = passRatePercent !== null ? `${passRatePercent.toFixed(1)}%` : "N/A";

  const meanDurationMs =
    totalRuns > 0
      ? orderedFilteredRuns.reduce((acc, r) => acc + (r.durationMs || 0), 0) / totalRuns
      : 0;
  const meanDurationFormatted = (meanDurationMs / 1000).toFixed(1) + "s";

  const recent5 = orderedFilteredRuns.slice(0, 5);
  const hasRecentFailures = recent5.some((r) => r.status === "FAILED");
  const latestStatus = orderedFilteredRuns[0]?.status;

  let bannerState: TestRunBannerState;
  let bannerLabel: string;

  if (totalRuns === 0) {
    bannerState = "NO_RUNS";
    bannerLabel = "No runs yet";
  } else if (hasRecentFailures) {
    bannerState = "REGRESSIONS";
    bannerLabel = "Regressions Detected";
  } else if (
    latestStatus === "CANCELLED" ||
    latestStatus === "SKIPPED" ||
    latestStatus === "NEUTRAL" ||
    latestStatus === "UNVERIFIED"
  ) {
    bannerState = "CANCELLED_OR_UNVERIFIED";
    bannerLabel =
      latestStatus === "CANCELLED"
        ? "Latest Run Cancelled"
        : "Unverified / No Verified Pass";
  } else if (verifiedRuns === 0) {
    if (runningOrQueuedRuns > 0) {
      bannerState = "PENDING";
      bannerLabel = "Pending / Running";
    } else {
      bannerState = "CANCELLED_OR_UNVERIFIED";
      bannerLabel = cancelledRuns > 0 ? "Cancelled Runs Only" : "Unverified Suites";
    }
  } else {
    bannerState = "ALL_GREEN";
    bannerLabel = "All Suites Green";
  }

  return {
    totalRuns,
    passedRuns,
    failedRuns,
    verifiedRuns,
    cancelledRuns,
    unverifiedOrSkippedRuns,
    runningOrQueuedRuns,
    passRatePercent,
    passRateDisplay,
    meanDurationFormatted,
    hasRecentFailures,
    bannerState,
    bannerLabel,
  };
}
