import type { Repository } from "@/types";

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
        tone: "sky",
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
  repo?: Partial<Repository> | null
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
  errorMessage: string | null;
  counts: {
    total: number;
    completed: number;
    pending: number;
    failed: number;
  };
}

/**
 * Summarizes batch-connect results accurately across completed, pending, and failed repos.
 */
export function summarizeBatchRepositoryConnectOutcome(
  repos: Array<Partial<Repository>>,
  fallbackCount: number
): BatchConnectOutcomeSummary {
  if (!Array.isArray(repos) || repos.length === 0) {
    return {
      kind: "PENDING",
      successMessage:
        fallbackCount > 0
          ? `Processed ${fallbackCount} repository/repositories; verify synchronization status below.`
          : "No repositories were connected.",
      errorMessage: null,
      counts: { total: fallbackCount, completed: 0, pending: fallbackCount, failed: 0 },
    };
  }

  let completed = 0;
  let pending = 0;
  let failed = 0;
  const failedNames: string[] = [];

  for (const r of repos) {
    const outcome = classifyRepositoryConnectOutcome(r.fullName || r.name || "repository", r);
    if (outcome.kind === "COMPLETED") {
      completed++;
    } else if (outcome.kind === "FAILED") {
      failed++;
      if (r.fullName || r.name) {
        failedNames.push(String(r.fullName || r.name));
      }
    } else {
      pending++;
    }
  }

  const total = repos.length;
  if (completed === total) {
    return {
      kind: "COMPLETED",
      successMessage: `Successfully connected and synchronized ${total} repository/repositories.`,
      errorMessage: null,
      counts: { total, completed, pending, failed },
    };
  }

  if (failed > 0) {
    const linkedParts: string[] = [];
    if (completed > 0) linkedParts.push(`${completed} synchronized`);
    if (pending > 0) linkedParts.push(`${pending} pending initial sync`);

    return {
      kind: "FAILED",
      successMessage:
        linkedParts.length > 0
          ? `Connected ${total} repository/repositories (${linkedParts.join(", ")}).`
          : null,
      errorMessage: `Initial synchronization failed for ${failed} connected repository/repositories${
        failedNames.length > 0 ? ` (${failedNames.join(", ")})` : ""
      }. Repository links were preserved; click Sync to retry.`,
      counts: { total, completed, pending, failed },
    };
  }

  return {
    kind: "PENDING",
    successMessage:
      completed > 0
        ? `Connected ${total} repository/repositories (${completed} synchronized, ${pending} pending initial synchronization).`
        : `Connected ${total} repository/repositories; initial synchronization is pending.`,
    errorMessage: null,
    counts: { total, completed, pending, failed },
  };
}
