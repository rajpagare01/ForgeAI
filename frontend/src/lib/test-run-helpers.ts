import { formatDate } from "./utils";

export interface SortableTestRunLike {
  id?: string;
  repositoryId?: string;
  status?: string;
  runStartedAt?: string | null;
  startedAt?: string | null;
  createdAt?: string | null;
  runTimestamp?: string | null;
  runNumber?: number | null;
  workflowRunId?: number | null;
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
