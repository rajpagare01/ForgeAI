import type {
  BatchConnectRepositoryResult,
  Repository,
  RepositorySyncStatusDto,
} from "@/types";

export type ResolvedProjectRepoSyncState =
  | "SYNCED"
  | "PENDING"
  | "SYNCING"
  | "STALE"
  | "FAILED"
  | "INACCESSIBLE"
  | "DISCONNECTED"
  | "UNKNOWN";

export type SyncTone = "emerald" | "sky" | "amber" | "rose" | "neutral";

export interface ProjectRepoSyncPresentation {
  state: ResolvedProjectRepoSyncState;
  label: string;
  tone: SyncTone;
  lastError?: string | null;
  lastSyncedAt?: string | null;
}

export interface ProjectRepositoryLinkInput {
  id?: string;
  repositoryId?: string;
  repositoryName?: string;
  name?: string;
  syncStatus?: string | null;
  lastError?: string | null;
  lastSyncedAt?: string | null;
}

const KNOWN_SYNC_STATES: ReadonlySet<ResolvedProjectRepoSyncState> = new Set([
  "SYNCED",
  "PENDING",
  "SYNCING",
  "STALE",
  "FAILED",
  "INACCESSIBLE",
  "DISCONNECTED",
]);

function normalizeSyncState(rawStatus?: string | null): ResolvedProjectRepoSyncState {
  if (!rawStatus || !rawStatus.trim()) {
    return "UNKNOWN";
  }
  const upper = rawStatus.trim().toUpperCase() as ResolvedProjectRepoSyncState;
  return KNOWN_SYNC_STATES.has(upper) ? upper : "UNKNOWN";
}

function lookupAuthoritativeRepo(
  repoId: string | undefined,
  authoritativeById?: Map<string, Repository> | Record<string, Repository> | null
): Repository | undefined {
  if (!repoId || !authoritativeById) {
    return undefined;
  }
  if (authoritativeById instanceof Map) {
    return authoritativeById.get(repoId);
  }
  return authoritativeById[repoId];
}

/**
 * Resolves the authoritative synchronization badge presentation for a project-linked repository.
 * A project repository link confirms linkage only; sync status must come from source-control.
 */
export function resolveProjectRepoSyncPresentation(
  link: ProjectRepositoryLinkInput,
  authoritativeById?: Map<string, Repository> | Record<string, Repository> | null
): ProjectRepoSyncPresentation {
  const repoId = link.repositoryId || link.id;
  const authoritative = lookupAuthoritativeRepo(repoId, authoritativeById);

  const rawStatus = authoritative?.syncStatus ?? link.syncStatus ?? null;
  const state = normalizeSyncState(rawStatus);
  const lastError = authoritative?.lastError ?? link.lastError ?? null;
  const lastSyncedAt = authoritative?.lastSyncedAt ?? authoritative?.lastSyncAt ?? link.lastSyncedAt ?? null;

  switch (state) {
    case "SYNCED":
      return {
        state,
        label: "Linked · Synced",
        tone: "emerald",
        lastError,
        lastSyncedAt,
      };
    case "PENDING":
      return {
        state,
        label: "Linked · Pending",
        tone: "amber",
        lastError,
        lastSyncedAt,
      };
    case "SYNCING":
      return {
        state,
        label: "Linked · Syncing",
        tone: "sky",
        lastError,
        lastSyncedAt,
      };
    case "STALE":
      return {
        state,
        label: "Linked · Stale",
        tone: "amber",
        lastError,
        lastSyncedAt,
      };
    case "FAILED":
      return {
        state,
        label: "Linked · Failed",
        tone: "rose",
        lastError,
        lastSyncedAt,
      };
    case "INACCESSIBLE":
      return {
        state,
        label: "Linked · Inaccessible",
        tone: "rose",
        lastError,
        lastSyncedAt,
      };
    case "DISCONNECTED":
      return {
        state,
        label: "Linked · Disconnected",
        tone: "amber",
        lastError,
        lastSyncedAt,
      };
    default:
      return {
        state: "UNKNOWN",
        label: "Linked · sync status unknown",
        tone: "neutral",
        lastError,
        lastSyncedAt,
      };
  }
}

export type ConnectSyncOutcomeKind = "COMPLETED" | "PENDING" | "FAILED";

export interface SingleConnectOutcome {
  kind: ConnectSyncOutcomeKind;
  message: string;
}

/**
 * Classifies a repository connect response so the UI never reports
 * "connected and synchronized" unless synchronization actually completed.
 */
export function classifyRepositoryConnectOutcome(
  fullName: string,
  repo?: Partial<Repository> | Partial<BatchConnectRepositoryResult> | null
): SingleConnectOutcome {
  const name = repo?.fullName || fullName;
  const rawStatus = (repo?.syncStatus || "").trim().toUpperCase();
  const rawOutcome = (repo?.syncOutcome || "").trim().toUpperCase();
  const detail = repo?.lastError ? ` (${repo.lastError})` : "";

  if (rawStatus === "SYNCED" || (!rawStatus && rawOutcome === "COMPLETED")) {
    return {
      kind: "COMPLETED",
      message: `Repository '${name}' connected and synchronized.`,
    };
  }

  if (
    rawStatus === "FAILED" ||
    rawStatus === "INACCESSIBLE" ||
    rawStatus === "DISCONNECTED" ||
    rawOutcome === "FAILED"
  ) {
    return {
      kind: "FAILED",
      message: `Repository '${name}' was linked to this workspace, but initial synchronization failed${detail}. Use Sync to retry without reconnecting.`,
    };
  }

  return {
    kind: "PENDING",
    message: `Repository '${name}' was linked to this workspace; initial synchronization is pending${detail}.`,
  };
}

export interface BatchConnectOutcomeSummary {
  kind: ConnectSyncOutcomeKind;
  successMessage: string | null;
  warningMessage: string | null;
  errorMessage: string | null;
  hasConnected: boolean;
  counts: {
    total: number;
    completed: number;
    pending: number;
    failed: number;
    rejected: number;
  };
}

export interface ReconcileOutcome {
  kind: "COMPLETED" | "PENDING" | "FAILED" | "UNVERIFIED";
  successMessage: string | null;
  warningMessage: string | null;
  errorMessage: string | null;
}

/**
 * Classifies POST /api/v1/repositories/{id}/reconcile responses so HTTP 200 with
 * FAILED/PENDING/unknown syncStatus never reports "synchronized successfully".
 */
export function classifyRepositoryReconcileOutcome(
  fullName: string,
  statusDto?: Partial<RepositorySyncStatusDto> | null
): ReconcileOutcome {
  const name = statusDto?.repositoryFullName || fullName;
  const rawStatus = (statusDto?.syncStatus || "").trim().toUpperCase();
  const rawOutcome = (statusDto?.syncOutcome || "").trim().toUpperCase();
  const reason = statusDto?.lastError?.trim() || "";
  const retryHint =
    typeof statusDto?.retryAfterSeconds === "number" && statusDto.retryAfterSeconds > 0
      ? ` Retry after ${statusDto.retryAfterSeconds}s.`
      : "";

  if (rawStatus === "SYNCED" && rawOutcome !== "NOT_QUERIED" && rawOutcome !== "RATE_LIMITED") {
    return {
      kind: "COMPLETED",
      successMessage: `Repository '${name}' synchronized successfully.`,
      warningMessage: null,
      errorMessage: null,
    };
  }

  if (rawOutcome === "NOT_QUERIED") {
    return {
      kind: "PENDING",
      successMessage: null,
      warningMessage: `Synchronization for '${name}' could not be verified (${reason || "GitHub App not configured or installation missing"}).`,
      errorMessage: null,
    };
  }

  if (rawStatus === "FAILED" || rawStatus === "INACCESSIBLE" || rawStatus === "DISCONNECTED") {
    return {
      kind: "FAILED",
      successMessage: null,
      warningMessage: null,
      errorMessage: `Synchronization failed for '${name}'${reason ? `: ${reason}` : "."}`,
    };
  }

  if (rawStatus === "PENDING" || rawStatus === "SYNCING" || rawStatus === "STALE") {
    return {
      kind: "PENDING",
      successMessage: null,
      warningMessage: `Synchronization for '${name}' is ${rawStatus.toLowerCase()}${reason ? `: ${reason}` : "."}${retryHint}`,
      errorMessage: null,
    };
  }

  return {
    kind: "UNVERIFIED",
    successMessage: null,
    warningMessage: `Synchronization status for '${name}' could not be verified. Check repository status below.`,
    errorMessage: null,
  };
}

/**
 * Executes manual repository reconcile, refreshes the workspace repository list,
 * and applies the outcome message strictly after the refresh completes.
 */
export async function executeRepositoryManualSync(params: {
  repoId: string;
  fullName: string;
  workspaceId: string;
  reconcileFn: (endpoint: string) => Promise<Partial<RepositorySyncStatusDto> | null | undefined>;
  refreshFn: () => Promise<void>;
  formatErrorFn: (err: unknown, fallback: string) => string;
  setSuccess: (msg: string | null) => void;
  setWarning: (msg: string | null) => void;
  setError: (msg: string | null) => void;
}): Promise<ReconcileOutcome | null> {
  const {
    repoId,
    fullName,
    workspaceId,
    reconcileFn,
    refreshFn,
    formatErrorFn,
    setSuccess,
    setWarning,
    setError,
  } = params;

  setError(null);
  setWarning(null);
  setSuccess(null);

  try {
    const statusDto = await reconcileFn(
      `/api/v1/repositories/${repoId}/reconcile?workspaceId=${workspaceId}`
    );
    const outcome = classifyRepositoryReconcileOutcome(fullName, statusDto);
    let refreshWarning: string | null = null;
    try {
      await refreshFn();
    } catch (refreshErr) {
      refreshWarning = formatErrorFn(
        refreshErr,
        `Reconciled '${fullName}', but failed to refresh repository list.`
      );
    }
    setSuccess(outcome.successMessage);
    setWarning(
      refreshWarning
        ? [outcome.warningMessage, refreshWarning].filter(Boolean).join(" ")
        : outcome.warningMessage
    );
    setError(outcome.errorMessage);
    return outcome;
  } catch (err) {
    setSuccess(null);
    setWarning(null);
    setError(formatErrorFn(err, `Failed to synchronize repository '${fullName}'.`));
    return null;
  }
}

/**
 * Summarizes batch-connect results accurately across connected (synced, pending,
 * sync-failed) and rejected repositories, naming each item explicitly.
 */
export function summarizeBatchRepositoryConnectOutcome(
  repos: Array<Partial<Repository> | Partial<BatchConnectRepositoryResult>>,
  fallbackCount: number
): BatchConnectOutcomeSummary {
  if (!Array.isArray(repos) || repos.length === 0) {
    return {
      kind: "PENDING",
      successMessage: null,
      warningMessage:
        fallbackCount > 0
          ? `Processed ${fallbackCount} repository/repositories; verify synchronization status below.`
          : "No repositories were connected.",
      errorMessage: null,
      hasConnected: false,
      counts: { total: fallbackCount, completed: 0, pending: fallbackCount, failed: 0, rejected: 0 },
    };
  }

  let completed = 0;
  let pending = 0;
  let failed = 0;
  let rejected = 0;

  const syncedNames: string[] = [];
  const pendingDetails: string[] = [];
  const syncFailedDetails: string[] = [];
  const rejectedDetails: string[] = [];

  for (const r of repos) {
    const item = r as Partial<BatchConnectRepositoryResult>;
    const name = String(item.fullName || item.name || "repository");
    const explicitOutcome = (item.outcome || "").trim().toUpperCase();
    const isRejected =
      explicitOutcome === "REJECTED" ||
      item.connected === false ||
      (item.syncOutcome || "").trim().toUpperCase() === "REJECTED";

    if (isRejected) {
      rejected++;
      const reason = item.message?.trim() || item.lastError?.trim() || "connection rejected";
      rejectedDetails.push(`${name} (${reason})`);
      continue;
    }

    const outcome = classifyRepositoryConnectOutcome(name, r);
    if (outcome.kind === "COMPLETED") {
      completed++;
      syncedNames.push(name);
    } else if (outcome.kind === "FAILED") {
      failed++;
      const reason = item.lastError?.trim();
      syncFailedDetails.push(reason ? `${name} (${reason})` : name);
    } else {
      pending++;
      const reason = item.lastError?.trim();
      pendingDetails.push(reason ? `${name} (${reason})` : name);
    }
  }

  const total = repos.length;
  const connectedCount = completed + pending + failed;

  if (completed === total) {
    return {
      kind: "COMPLETED",
      successMessage: `Connected and synchronized ${total} repository/repositories: ${syncedNames.join(", ")}.`,
      warningMessage: null,
      errorMessage: null,
      hasConnected: true,
      counts: { total, completed, pending, failed, rejected },
    };
  }

  const successMessage =
    syncedNames.length > 0
      ? `Connected and synchronized: ${syncedNames.join(", ")}.`
      : null;
  const warningMessage =
    pendingDetails.length > 0
      ? `Connected with pending initial synchronization: ${pendingDetails.join("; ")}.`
      : null;

  const errorParts: string[] = [];
  if (syncFailedDetails.length > 0) {
    errorParts.push(
      `Linked, but initial synchronization failed for: ${syncFailedDetails.join("; ")}. Click Sync to retry.`
    );
  }
  if (rejectedDetails.length > 0) {
    errorParts.push(`Rejected (not connected): ${rejectedDetails.join("; ")}.`);
  }
  const errorMessage = errorParts.length > 0 ? errorParts.join(" ") : null;

  return {
    kind: errorMessage ? "FAILED" : "PENDING",
    successMessage,
    warningMessage,
    errorMessage,
    hasConnected: connectedCount > 0,
    counts: { total, completed, pending, failed, rejected },
  };
}

/**
 * Executes batch repository connect, always refreshes the workspace repository list
 * when any item completed or partially processed, and preserves per-repo outcomes.
 */
export async function executeRepositoryBatchImport(params: {
  repositoryNames: string[];
  workspaceId: string;
  batchConnectFn: (
    endpoint: string,
    payload: { repositoryNames: string[]; workspaceId: string }
  ) => Promise<Array<Partial<BatchConnectRepositoryResult>>>;
  refreshFn: () => Promise<void>;
  formatErrorFn: (err: unknown, fallback: string) => string;
  setSuccess: (msg: string | null) => void;
  setWarning: (msg: string | null) => void;
  setError: (msg: string | null) => void;
}): Promise<BatchConnectOutcomeSummary | null> {
  const {
    repositoryNames,
    workspaceId,
    batchConnectFn,
    refreshFn,
    formatErrorFn,
    setSuccess,
    setWarning,
    setError,
  } = params;

  setError(null);
  setWarning(null);
  setSuccess(null);

  try {
    const res = await batchConnectFn("/api/v1/repositories/batch-connect", {
      repositoryNames,
      workspaceId,
    });
    const summary = summarizeBatchRepositoryConnectOutcome(
      Array.isArray(res) ? res : [],
      repositoryNames.length
    );
    await refreshFn();
    setSuccess(summary.successMessage);
    setWarning(summary.warningMessage);
    setError(summary.errorMessage);
    return summary;
  } catch (err) {
    try {
      await refreshFn();
    } catch {
      // ignore secondary refresh failure so primary batch error stays visible
    }
    setSuccess(null);
    setWarning(null);
    setError(formatErrorFn(err, "Failed to import selected repositories."));
    return null;
  }
}
