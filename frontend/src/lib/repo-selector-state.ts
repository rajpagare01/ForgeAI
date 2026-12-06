import type { Repository } from "@/types";

export type RepoLoadStatus = "loading" | "loaded" | "error";

export interface RepoSelectorViewState {
  showLoading: boolean;
  showError: boolean;
  showEmpty: boolean;
  showSelector: boolean;
}

/**
 * Maps raw API repository objects and sorts them deterministically by fullName.
 */
export function mapAndSortRepositories(data: any[]): Repository[] {
  const mapped: Repository[] = data.map((r) => ({
    id: r.id,
    workspaceId: r.workspaceId,
    organizationId: r.organizationId,
    scope: r.scope,
    name: r.name,
    fullName: r.fullName,
    defaultBranch: r.defaultBranch || "main",
    isPrivate: typeof r.isPrivate === "boolean" ? r.isPrivate : null,
    webhookInstalled: r.webhookInstalled ?? true,
    openPullRequestsCount: r.openPullRequestsCount ?? 0,
    lastSyncAt: r.lastSyncAt || r.lastSyncedAt || "",
    lastSyncedAt: r.lastSyncedAt || null,
    syncStatus: r.syncStatus,
    syncOutcome: r.syncOutcome,
    latestObservedSha: r.latestObservedSha || null,
    latestIndexedSha: r.latestIndexedSha || null,
    lastError: r.lastError || null,
  }));
  mapped.sort((a, b) => a.fullName.localeCompare(b.fullName));
  return mapped;
}

/**
 * Picks the deterministic selected repository ID for a freshly loaded workspace repository list.
 */
export function selectNextRepositoryId(
  mapped: Repository[],
  currentSelected: string,
  queryRepoId?: string | null,
  savedRepoId?: string | null
): string {
  if (currentSelected && mapped.some((r) => r.id === currentSelected)) {
    return currentSelected;
  }
  if (queryRepoId && mapped.some((r) => r.id === queryRepoId)) {
    return queryRepoId;
  }
  if (savedRepoId && mapped.some((r) => r.id === savedRepoId)) {
    return savedRepoId;
  }
  if (mapped.length > 0) {
    return mapped[0].id;
  }
  return "";
}

/**
 * Ensures late responses or errors from an earlier request or workspace cannot overwrite
 * the currently active workspace's repository selector state.
 */
export function shouldApplyRepoFetchResult(
  requestSeq: number,
  latestSeq: number,
  requestScopeId: string,
  activeScopeId: string
): boolean {
  return requestSeq === latestSeq && requestScopeId === activeScopeId;
}

/**
 * Computes unambiguous selector UI state so "No repositories connected" appears only after
 * a confirmed successful empty fetch, never during loading or error states.
 */
export function deriveRepoSelectorViewState(params: {
  isLoadingRepos: boolean;
  repoLoadStatus: RepoLoadStatus;
  repoLoadError: string | null;
  repositories: Repository[];
}): RepoSelectorViewState {
  const { isLoadingRepos, repoLoadStatus, repoLoadError, repositories } = params;
  const showLoading = (isLoadingRepos || repoLoadStatus === "loading") && repositories.length === 0;
  const showError = !showLoading && (repoLoadStatus === "error" || repoLoadError !== null);
  const showEmpty = !showLoading && !showError && repoLoadStatus === "loaded" && repositories.length === 0;
  const showSelector = !showLoading && !showError && repositories.length > 0;
  return { showLoading, showError, showEmpty, showSelector };
}

export interface RepositoryVisibilityPresentation {
  state: "PRIVATE" | "PUBLIC" | "UNKNOWN";
  label: "Private" | "Public" | "Unknown";
}

export function resolveRepositoryVisibilityPresentation(
  isPrivate: boolean | null | undefined
): RepositoryVisibilityPresentation {
  if (isPrivate === true) {
    return { state: "PRIVATE", label: "Private" };
  }
  if (isPrivate === false) {
    return { state: "PUBLIC", label: "Public" };
  }
  return { state: "UNKNOWN", label: "Unknown" };
}

export interface WorkspaceRepoStoreState {
  activeScopeId: string;
  latestSeq: number;
  repositories: Repository[];
  selectedRepoId: string;
  isLoadingRepos: boolean;
  repoLoadStatus: RepoLoadStatus;
  repoLoadError: string | null;
}

/**
 * Testable state-machine driver mirroring fetchRepositories & workspace switching in ai-insights/page.tsx.
 */
export async function executeWorkspaceScopedRepoLoad(
  store: WorkspaceRepoStoreState,
  fetcher: (scopeId: string) => Promise<any[]>,
  formatError: (err: unknown) => string = (err) =>
    err instanceof Error && err.message ? err.message : "Failed to load repositories"
): Promise<void> {
  const requestScopeId = store.activeScopeId;
  const requestSeq = ++store.latestSeq;
  store.isLoadingRepos = true;
  store.repoLoadStatus = "loading";
  store.repoLoadError = null;

  try {
    const data = await fetcher(requestScopeId);
    if (!shouldApplyRepoFetchResult(requestSeq, store.latestSeq, requestScopeId, store.activeScopeId)) {
      return;
    }
    if (!Array.isArray(data)) {
      throw new Error("Unexpected repository list payload");
    }
    const mapped = mapAndSortRepositories(data);
    store.repositories = mapped;
    store.selectedRepoId = selectNextRepositoryId(mapped, store.selectedRepoId);
    store.repoLoadStatus = "loaded";
    store.repoLoadError = null;
    store.isLoadingRepos = false;
  } catch (err: any) {
    if (
      err?.name === "AbortError" ||
      !shouldApplyRepoFetchResult(requestSeq, store.latestSeq, requestScopeId, store.activeScopeId)
    ) {
      return;
    }
    store.repositories = [];
    store.selectedRepoId = "";
    store.repoLoadStatus = "error";
    store.repoLoadError = formatError(err);
    store.isLoadingRepos = false;
  }
}
