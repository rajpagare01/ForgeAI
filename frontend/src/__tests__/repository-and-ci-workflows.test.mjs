import test from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";

const {
  resolveProjectRepoSyncPresentation,
  classifyRepositoryConnectOutcome,
  classifyRepositoryReconcileOutcome,
  executeRepositoryManualSync,
  summarizeBatchRepositoryConnectOutcome,
  executeRepositoryBatchImport,
} = await import("../lib/repository-sync-helpers.ts");

const {
  deriveRepoSelectorViewState,
  executeWorkspaceScopedRepoLoad,
  mapAndSortRepositories,
} = await import("../lib/repo-selector-state.ts");

const {
  resolveTestRunTimestamp,
  orderAndFilterTestRuns,
  hasRecentTestRunFailures,
  formatTestRunTimestamp,
} = await import("../lib/test-run-helpers.ts");

const {
  workspaceCache,
} = await import("../lib/workspace-cache.ts");

const {
  buildTenantScope,
  executeRepositoriesSplitLoad,
} = await import("../lib/workspace-data-loaders.ts");

// ---------------------------------------------------------------------------
// Bug 2: Project traceability repository sync status presentation
// ---------------------------------------------------------------------------

test("Bug 2: resolveProjectRepoSyncPresentation handles SYNCED, FAILED, and unknown states accurately", () => {
  const authoritativeRepos = {
    "repo-synced": {
      id: "repo-synced",
      name: "ForgeAI",
      fullName: "rajpagare01/ForgeAI",
      defaultBranch: "main",
      isPrivate: false,
      webhookInstalled: true,
      openPullRequestsCount: 0,
      lastSyncAt: "2026-11-15T12:00:00Z",
      syncStatus: "SYNCED",
    },
    "repo-failed": {
      id: "repo-failed",
      name: "empty-repo",
      fullName: "rajpagare01/empty-repo",
      defaultBranch: "main",
      isPrivate: true,
      webhookInstalled: true,
      openPullRequestsCount: 0,
      lastSyncAt: "2026-11-15T12:00:00Z",
      syncStatus: "FAILED",
      lastError: "Git Repository is empty",
    },
  };

  const syncedBadge = resolveProjectRepoSyncPresentation(
    { repositoryId: "repo-synced", repositoryName: "rajpagare01/ForgeAI" },
    authoritativeRepos
  );
  assert.equal(syncedBadge.state, "SYNCED");
  assert.equal(syncedBadge.label, "Linked · Synced");
  assert.equal(syncedBadge.tone, "emerald");

  const failedBadge = resolveProjectRepoSyncPresentation(
    { repositoryId: "repo-failed", repositoryName: "rajpagare01/empty-repo" },
    authoritativeRepos
  );
  assert.equal(failedBadge.state, "FAILED");
  assert.equal(failedBadge.label, "Linked · Failed");
  assert.equal(failedBadge.tone, "rose");
  assert.equal(failedBadge.lastError, "Git Repository is empty");

  // Linked in project_repository_links, but missing/unavailable in source-control
  const unknownBadge = resolveProjectRepoSyncPresentation(
    { repositoryId: "fb24d16c-09a6-4b70-b10a-9da23dd6e264", repositoryName: "rajpagare01/ForgeAI" },
    authoritativeRepos
  );
  assert.equal(unknownBadge.state, "UNKNOWN");
  assert.equal(unknownBadge.label, "Linked · sync status unknown");
  assert.equal(unknownBadge.tone, "neutral");

  // Also check source file removed hardcoded SYNCED badge
  const traceabilityPage = fs.readFileSync(
    path.resolve(process.cwd(), "src/app/(dashboard)/projects/[projectId]/traceability/page.tsx"),
    "utf8"
  );
  assert.doesNotMatch(traceabilityPage, />\s*SYNCED\s*<\/Badge>/);
});

// ---------------------------------------------------------------------------
// Bug 3: Repository connect outcome classification
// ---------------------------------------------------------------------------

test("Bug 3: Repository connect outcome reports 'connected and synchronized' ONLY when SYNCED completes", () => {
  const syncedOutcome = classifyRepositoryConnectOutcome("rajpagare01/ForgeAI", {
    fullName: "rajpagare01/ForgeAI",
    syncStatus: "SYNCED",
    syncOutcome: "COMPLETED",
  });
  assert.equal(syncedOutcome.kind, "COMPLETED");
  assert.match(syncedOutcome.message, /connected and synchronized/i);

  const pendingOutcome = classifyRepositoryConnectOutcome("rajpagare01/rate-limited", {
    fullName: "rajpagare01/rate-limited",
    syncStatus: "PENDING",
    syncOutcome: "PENDING",
    lastError: "Rate limited",
  });
  assert.equal(pendingOutcome.kind, "PENDING");
  assert.doesNotMatch(pendingOutcome.message, /connected and synchronized/i);
  assert.match(pendingOutcome.message, /pending/i);

  const failedOutcome = classifyRepositoryConnectOutcome("rajpagare01/Bank-managment-system", {
    fullName: "rajpagare01/Bank-managment-system",
    syncStatus: "FAILED",
    syncOutcome: "FAILED",
    lastError: "Git Repository is empty",
  });
  assert.equal(failedOutcome.kind, "FAILED");
  assert.doesNotMatch(failedOutcome.message, /connected and synchronized/i);
  assert.match(failedOutcome.message, /failed/i);
  assert.match(failedOutcome.message, /Git Repository is empty/);

  const batchMixed = summarizeBatchRepositoryConnectOutcome(
    [
      { fullName: "a/ok", syncStatus: "SYNCED" },
      { fullName: "a/fail", syncStatus: "FAILED", lastError: "409" },
    ],
    2
  );
  assert.equal(batchMixed.kind, "FAILED");
  assert.ok(batchMixed.errorMessage);
  assert.doesNotMatch(batchMixed.successMessage || "", /imported and synchronized/i);
});

// ---------------------------------------------------------------------------
// Bug 4: PR & Code Intelligence repo selector loading / empty / error / race
// ---------------------------------------------------------------------------

test("Bug 4: Repo selector distinguishes empty response from loading error and supports successful retry", async () => {
  // 1. Successful empty response -> shows "No repositories connected"
  const emptyStore = {
    activeScopeId: "ws-personal-1",
    latestSeq: 0,
    repositories: [],
    selectedRepoId: "",
    isLoadingRepos: true,
    repoLoadStatus: "loading",
    repoLoadError: null,
  };
  await executeWorkspaceScopedRepoLoad(emptyStore, async () => []);
  const emptyView = deriveRepoSelectorViewState(emptyStore);
  assert.equal(emptyView.showLoading, false);
  assert.equal(emptyView.showError, false);
  assert.equal(emptyView.showEmpty, true);
  assert.equal(emptyView.showSelector, false);

  // 2. Failed request -> shows error & Retry (NOT empty), followed by successful retry
  const retryStore = {
    activeScopeId: "ws-personal-1",
    latestSeq: 0,
    repositories: [],
    selectedRepoId: "",
    isLoadingRepos: true,
    repoLoadStatus: "loading",
    repoLoadError: null,
  };
  await executeWorkspaceScopedRepoLoad(retryStore, async () => {
    throw new Error("Gateway returned 503 Service Unavailable");
  });
  const errView = deriveRepoSelectorViewState(retryStore);
  assert.equal(errView.showError, true);
  assert.equal(errView.showEmpty, false);
  assert.match(retryStore.repoLoadError, /503 Service Unavailable/);

  await executeWorkspaceScopedRepoLoad(retryStore, async () => [
    { id: "r1", fullName: "rajpagare01/ForgeAI", defaultBranch: "main" },
  ]);
  const recoveredView = deriveRepoSelectorViewState(retryStore);
  assert.equal(recoveredView.showError, false);
  assert.equal(recoveredView.showEmpty, false);
  assert.equal(recoveredView.showSelector, true);
  assert.equal(retryStore.selectedRepoId, "r1");
  assert.equal(retryStore.repositories.length, 1);
});

test("Bug 4: Switching workspaces during an in-flight request prevents late stale response overwrite", async () => {
  const store = {
    activeScopeId: "ws-a",
    latestSeq: 0,
    repositories: [],
    selectedRepoId: "",
    isLoadingRepos: true,
    repoLoadStatus: "loading",
    repoLoadError: null,
  };

  let resolveWsA;
  const slowWsAPromise = executeWorkspaceScopedRepoLoad(
    store,
    () =>
      new Promise((resolve) => {
        resolveWsA = resolve;
      })
  );

  // Switch workspace to B while A is still in flight
  store.activeScopeId = "ws-b";
  store.selectedRepoId = "";
  store.repositories = [];

  await executeWorkspaceScopedRepoLoad(store, async () => [
    { id: "repo-b-1", fullName: "org-b/service", defaultBranch: "main" },
  ]);

  assert.equal(store.selectedRepoId, "repo-b-1");
  assert.deepEqual(
    store.repositories.map((r) => r.id),
    ["repo-b-1"]
  );

  // Now resolve the late response from Workspace A with a different repo
  resolveWsA([{ id: "repo-a-stale", fullName: "ws-a/old-repo", defaultBranch: "main" }]);
  await slowWsAPromise;

  // Workspace B selector MUST remain intact
  assert.equal(store.selectedRepoId, "repo-b-1");
  assert.deepEqual(
    store.repositories.map((r) => r.id),
    ["repo-b-1"]
  );
  assert.equal(store.repoLoadError, null);
});

// ---------------------------------------------------------------------------
// Bug 5: CI run sorting, missing dates last, tie-breaker, recent health
// ---------------------------------------------------------------------------

test("Bug 5: Orders shuffled CI runs Most Recent First by startedAt so old failed run does not poison 5-run health", () => {
  const shuffledRuns = [
    // Old Nov 2 failed run ingested late (createdAt Dec 1!) sitting FIRST in shuffled backend array
    {
      id: "run-old-failed",
      repositoryId: "repo-1",
      runNumber: 80,
      status: "FAILED",
      startedAt: "2026-11-02T09:33:07Z",
      createdAt: "2026-12-01T14:10:00Z",
    },
    // Missing & invalid timestamp runs
    {
      id: "run-invalid-date",
      repositoryId: "repo-1",
      status: "FAILED",
      startedAt: "not-a-date",
      createdAt: "",
    },
    {
      id: "run-missing-date",
      repositoryId: "repo-1",
      status: "PASSED",
      startedAt: null,
      createdAt: null,
    },
    // Five newer passing runs (Nov 9 -> Nov 15) in shuffled order
    {
      id: "run-nov-09",
      repositoryId: "repo-1",
      runNumber: 90,
      status: "PASSED",
      startedAt: "2026-11-09T17:43:19Z",
      createdAt: "2026-11-09T17:45:00Z",
    },
    {
      id: "run-nov-12",
      repositoryId: "repo-1",
      runNumber: 96,
      status: "PASSED",
      startedAt: "2026-11-12T10:28:42Z",
      createdAt: "2026-11-12T10:30:00Z",
    },
    {
      id: "run-nov-15",
      repositoryId: "repo-1",
      runNumber: 102,
      status: "PASSED",
      startedAt: "2026-11-15T20:04:51Z",
      createdAt: "2026-11-15T20:06:00Z",
    },
    {
      id: "run-nov-10",
      repositoryId: "repo-1",
      runNumber: 92,
      status: "PASSED",
      startedAt: "2026-11-10T11:12:57Z",
      createdAt: "2026-11-10T11:15:00Z",
    },
    {
      id: "run-nov-11",
      repositoryId: "repo-1",
      runNumber: 95,
      status: "PASSED",
      startedAt: "2026-11-11T05:20:20Z",
      createdAt: "2026-11-11T06:21:00Z",
    },
    // Equal-timestamp tie-breaker check (Nov 15 same second, runNumber 103 > 102, and id tie-breaker)
    {
      id: "run-other-repo",
      repositoryId: "repo-2",
      runNumber: 1,
      status: "FAILED",
      startedAt: "2026-11-25T10:00:00Z",
      createdAt: "2026-11-25T10:00:00Z",
    },
  ];

  // Filter by repo-1 and sort consistently
  const ordered = orderAndFilterTestRuns(shuffledRuns, "repo-1");
  assert.deepEqual(
    ordered.map((r) => r.id),
    [
      "run-nov-15",
      "run-nov-12",
      "run-nov-11",
      "run-nov-10",
      "run-nov-09",
      "run-old-failed",
      "run-invalid-date",
      "run-missing-date",
    ]
  );

  // Five-run regression indicator inspects the 5 newest ordered runs -> all 5 PASSED!
  assert.equal(hasRecentTestRunFailures(ordered), false);

  // Unknown/missing timestamps do not substitute current time
  assert.equal(resolveTestRunTimestamp({ startedAt: null, createdAt: null }), null);
  assert.equal(formatTestRunTimestamp(null), "Unknown date");
  assert.equal(formatTestRunTimestamp("not-a-date"), "Unknown date");

  // Deterministic tie-breaker when timestamps match
  const tied = orderAndFilterTestRuns(
    [
      { id: "run-b", runNumber: 5, startedAt: "2026-11-15T12:00:00Z" },
      { id: "run-a", runNumber: 5, startedAt: "2026-11-15T12:00:00Z" },
      { id: "run-c", runNumber: 6, startedAt: "2026-11-15T12:00:00Z" },
    ],
    "ALL"
  );
  assert.deepEqual(
    tied.map((r) => r.id),
    ["run-c", "run-a", "run-b"]
  );
});

// ---------------------------------------------------------------------------
// Follow-up Bug 2: Manual Sync reads reconcile outcome & preserves alert across refresh
// ---------------------------------------------------------------------------

test("Follow-up Bug 2: executeRepositoryManualSync handles HTTP 200 FAILED, SYNCED, PENDING, unverified, and request errors without losing alert on refresh", async () => {
  const createUiHarness = (initialRepos) => {
    const state = {
      repositories: [...initialRepos],
      success: "stale success",
      warning: "stale warning",
      error: "stale error",
      refreshCalls: 0,
    };
    const fetchData = async ({ preserveAlerts = false } = {}) => {
      state.refreshCalls += 1;
      if (!preserveAlerts) {
        state.error = null;
        state.warning = null;
        state.success = null;
      }
      // Refresh returns latest repositories from backend
      state.repositories = [...state.latestBackendRepos];
    };
    state.latestBackendRepos = [...initialRepos];
    return { state, fetchData };
  };

  // 1. HTTP 200 with syncStatus: FAILED -> error shows backend reason, repo remains visible, refresh preserves error
  {
    const initialRepos = [
      { id: "repo-1", fullName: "rajpagare01/ForgeAI", syncStatus: "PENDING" },
    ];
    const { state, fetchData } = createUiHarness(initialRepos);
    state.latestBackendRepos = [
      {
        id: "repo-1",
        fullName: "rajpagare01/ForgeAI",
        syncStatus: "FAILED",
        lastError: "GitHub branch HEAD lookup returned 502 Bad Gateway",
      },
    ];

    const outcome = await executeRepositoryManualSync({
      repoId: "repo-1",
      fullName: "rajpagare01/ForgeAI",
      workspaceId: "ws-1",
      reconcileFn: async () => ({
        repositoryId: "repo-1",
        repositoryFullName: "rajpagare01/ForgeAI",
        syncStatus: "FAILED",
        lastError: "GitHub branch HEAD lookup returned 502 Bad Gateway",
      }),
      refreshFn: () => fetchData({ preserveAlerts: true }),
      formatErrorFn: (err, fallback) => (err instanceof Error ? err.message : fallback),
      setSuccess: (v) => { state.success = v; },
      setWarning: (v) => { state.warning = v; },
      setError: (v) => { state.error = v; },
    });

    assert.equal(outcome?.kind, "FAILED");
    assert.equal(state.refreshCalls, 1);
    assert.equal(state.repositories.length, 1);
    assert.equal(state.repositories[0].syncStatus, "FAILED");
    assert.equal(state.success, null);
    assert.equal(state.warning, null);
    assert.match(state.error || "", /rajpagare01\/ForgeAI/);
    assert.match(state.error || "", /502 Bad Gateway/);
  }

  // 2. HTTP 200 with syncStatus: SYNCED -> success message confirmed and preserved after refresh
  {
    const { state, fetchData } = createUiHarness([
      { id: "repo-1", fullName: "rajpagare01/ForgeAI", syncStatus: "FAILED" },
    ]);
    state.latestBackendRepos = [
      { id: "repo-1", fullName: "rajpagare01/ForgeAI", syncStatus: "SYNCED" },
    ];

    const outcome = await executeRepositoryManualSync({
      repoId: "repo-1",
      fullName: "rajpagare01/ForgeAI",
      workspaceId: "ws-1",
      reconcileFn: async () => ({
        repositoryId: "repo-1",
        repositoryFullName: "rajpagare01/ForgeAI",
        syncStatus: "SYNCED",
      }),
      refreshFn: () => fetchData({ preserveAlerts: true }),
      formatErrorFn: (err, fallback) => (err instanceof Error ? err.message : fallback),
      setSuccess: (v) => { state.success = v; },
      setWarning: (v) => { state.warning = v; },
      setError: (v) => { state.error = v; },
    });

    assert.equal(outcome?.kind, "COMPLETED");
    assert.equal(state.refreshCalls, 1);
    assert.equal(state.error, null);
    assert.equal(state.warning, null);
    assert.match(state.success || "", /rajpagare01\/ForgeAI/);
    assert.match(state.success || "", /synchronized successfully/i);
  }

  // 3. HTTP 200 with PENDING and unverified empty payload -> warning message (never success)
  {
    const pendingRes = classifyRepositoryReconcileOutcome("rajpagare01/rate-repo", {
      syncStatus: "PENDING",
      lastError: "GitHub API rate limit exceeded; retry after 60s",
    });
    assert.equal(pendingRes.kind, "PENDING");
    assert.equal(pendingRes.successMessage, null);
    assert.match(pendingRes.warningMessage || "", /rate limit exceeded/i);

    const unverifiedRes = classifyRepositoryReconcileOutcome("rajpagare01/ForgeAI", {});
    assert.equal(unverifiedRes.kind, "UNVERIFIED");
    assert.equal(unverifiedRes.successMessage, null);
    assert.match(unverifiedRes.warningMessage || "", /could not be verified/i);
  }

  // 4. Network / HTTP error during reconcile -> shows formatted error, no success
  {
    const { state, fetchData } = createUiHarness([
      { id: "repo-1", fullName: "rajpagare01/ForgeAI", syncStatus: "SYNCED" },
    ]);

    const outcome = await executeRepositoryManualSync({
      repoId: "repo-1",
      fullName: "rajpagare01/ForgeAI",
      workspaceId: "ws-1",
      reconcileFn: async () => {
        throw new Error("Gateway returned 504 Gateway Timeout");
      },
      refreshFn: () => fetchData({ preserveAlerts: true }),
      formatErrorFn: (err, fallback) => (err instanceof Error ? err.message : fallback),
      setSuccess: (v) => { state.success = v; },
      setWarning: (v) => { state.warning = v; },
      setError: (v) => { state.error = v; },
    });

    assert.equal(outcome, null);
    assert.equal(state.success, null);
    assert.equal(state.warning, null);
    assert.equal(state.error, "Gateway returned 504 Gateway Timeout");
    assert.equal(state.repositories.length, 1);
  }

  // Verify repositories/page.tsx uses executeRepositoryManualSync + preserveAlerts
  const repositoriesPage = fs.readFileSync(
    path.resolve(process.cwd(), "src/app/(dashboard)/repositories/page.tsx"),
    "utf8"
  );
  assert.match(repositoriesPage, /executeRepositoryManualSync\(/);
  assert.match(repositoriesPage, /preserveAlerts\s*:\s*true/);
  assert.match(repositoriesPage, /executeRepositoryBatchImport\(/);
});

// ---------------------------------------------------------------------------
// Follow-up Bug 3: Partial batch import refreshes list and names both outcomes
// ---------------------------------------------------------------------------

test("Follow-up Bug 3: executeRepositoryBatchImport refreshes after partial completion and identifies connected, sync-failed, and rejected repos by name", async () => {
  const uiState = {
    repositories: [],
    success: null,
    warning: null,
    error: null,
    refreshCalls: 0,
  };

  // Simulated server state after partial batch import: A connected, B rejected (belongs to another workspace), C linked with sync failure
  const serverRepos = [
    { id: "id-a", fullName: "rajpagare01/repo-a", syncStatus: "SYNCED", outcome: "CONNECTED_SYNCED", connected: true, httpStatus: 200 },
    { id: "id-c", fullName: "rajpagare01/repo-c", syncStatus: "FAILED", outcome: "CONNECTED_SYNC_FAILED", connected: true, httpStatus: 200, lastError: "Git Repository is empty" },
  ];

  const batchPayloadFromServer = [
    {
      id: "id-a",
      fullName: "rajpagare01/repo-a",
      syncStatus: "SYNCED",
      syncOutcome: "COMPLETED",
      outcome: "CONNECTED_SYNCED",
      connected: true,
      httpStatus: 200,
      message: "Connected and synchronized.",
    },
    {
      id: null,
      fullName: "rajpagare01/repo-b",
      syncStatus: null,
      syncOutcome: "REJECTED",
      outcome: "REJECTED",
      connected: false,
      httpStatus: 409,
      message: "Repository is already connected to another organization or workspace",
    },
    {
      id: "id-c",
      fullName: "rajpagare01/repo-c",
      syncStatus: "FAILED",
      syncOutcome: "FAILED",
      outcome: "CONNECTED_SYNC_FAILED",
      connected: true,
      httpStatus: 200,
      lastError: "Git Repository is empty",
      message: "Git Repository is empty",
    },
  ];

  const summary = await executeRepositoryBatchImport({
    repositoryNames: ["rajpagare01/repo-a", "rajpagare01/repo-b", "rajpagare01/repo-c"],
    workspaceId: "ws-personal-a",
    batchConnectFn: async () => batchPayloadFromServer,
    refreshFn: async () => {
      uiState.refreshCalls += 1;
      uiState.repositories = [...serverRepos];
    },
    formatErrorFn: (err, fallback) => (err instanceof Error ? err.message : fallback),
    setSuccess: (v) => { uiState.success = v; },
    setWarning: (v) => { uiState.warning = v; },
    setError: (v) => { uiState.error = v; },
  });

  assert.equal(uiState.refreshCalls, 1);
  assert.deepEqual(
    uiState.repositories.map((r) => r.fullName),
    ["rajpagare01/repo-a", "rajpagare01/repo-c"]
  );
  assert.equal(summary?.hasConnected, true);
  assert.deepEqual(summary?.counts, {
    total: 3,
    completed: 1,
    pending: 0,
    failed: 1,
    rejected: 1,
  });

  // UI displays both A's connection success and B/C's failure/rejection details by repository name
  assert.match(uiState.success || "", /Connected and synchronized:\s*rajpagare01\/repo-a/);
  assert.match(uiState.error || "", /Linked, but initial synchronization failed for:\s*rajpagare01\/repo-c \(Git Repository is empty\)/);
  assert.match(uiState.error || "", /Rejected \(not connected\):\s*rajpagare01\/repo-b \(Repository is already connected to another organization or workspace\)/);
});

// ---------------------------------------------------------------------------
// Issue 1 & 2: Repository visibility refresh on Sync & honest unverified/row parity
// ---------------------------------------------------------------------------

test("Issue 1 & 2: repositories page renders Never for unsynced rows, shows Pending Sync with lastError, and refreshes visibility from reconcile", () => {
  const repositoriesPage = fs.readFileSync(
    path.resolve(process.cwd(), "src/app/(dashboard)/repositories/page.tsx"),
    "utf8"
  );

  // lastSyncAt must not fabricate timestamp from r.updatedAt or show "Just now" when never synced
  assert.doesNotMatch(repositoriesPage, /lastSyncAt:\s*r\.lastSyncedAt\s*\|\|\s*r\.updatedAt/);
  assert.match(repositoriesPage, /repo\.lastSyncAt \? formatDate\(repo\.lastSyncAt\) : "Never"/);

  // Row renders backend lastError alongside Pending Sync & FAILED badges for banner/row parity
  assert.match(repositoriesPage, /Pending Sync/);
  assert.match(repositoriesPage, /repo\.lastError/);
  assert.match(repositoriesPage, /latestObservedSha/);

  // Reconcile outcome banner still distinguishes SYNCED, PENDING (NOT_QUERIED / rate-limited), and FAILED
  const pendingOutcome = classifyRepositoryReconcileOutcome("rajpagare01/ForgeAI", {
    syncStatus: "PENDING",
    syncOutcome: "NOT_QUERIED",
    lastError: "GitHub App is not configured — repository verification skipped.",
  });
  assert.equal(pendingOutcome.kind, "PENDING");
  assert.match(pendingOutcome.warningMessage || "", /could not be verified/i);

  const rateLimitedOutcome = classifyRepositoryReconcileOutcome("rajpagare01/ForgeAI", {
    syncStatus: "PENDING",
    syncOutcome: "RATE_LIMITED",
    retryAfterSeconds: 45,
    lastError: "Metadata refresh deferred (GitHub rate limit)",
  });
  assert.equal(rateLimitedOutcome.kind, "PENDING");
  assert.match(rateLimitedOutcome.warningMessage || "", /45s/);

  // Project traceability presentation agrees on PENDING/amber + visible lastError
  const pendingTraceBadge = resolveProjectRepoSyncPresentation(
    { repositoryId: "r-pending", syncStatus: "PENDING", lastError: "Synchronization unverified: GitHub App is not configured." }
  );
  assert.equal(pendingTraceBadge.state, "PENDING");
  assert.equal(pendingTraceBadge.label, "Linked · Pending");
  assert.equal(pendingTraceBadge.tone, "amber");
  const traceabilityPage = fs.readFileSync(
    path.resolve(process.cwd(), "src/app/(dashboard)/projects/[projectId]/traceability/page.tsx"),
    "utf8"
  );
  assert.match(traceabilityPage, /syncInfo\.tone === "amber"/);

  // Updated visibility from reconcile + list refresh updates Public/Private badge accurately
  const refreshedToPublic = mapAndSortRepositories([
    {
      id: "repo-1",
      name: "ForgeAI",
      fullName: "rajpagare01/ForgeAI",
      defaultBranch: "main",
      isPrivate: false,
      lastSyncedAt: "2026-12-01T12:00:00Z",
      syncStatus: "SYNCED",
    },
  ]);
  assert.equal(refreshedToPublic[0].isPrivate, false);
});

test("executeRepositoriesSplitLoad renders saved repositories immediately while GitHub discovery is delayed or fails", async () => {
  workspaceCache.clearAll();
  const scope = buildTenantScope({ userId: "u-1", organizationId: "org-core", workspaceId: "ws-core" });

  let resolveDiscovery;
  const deferredDiscovery = new Promise((resolve) => {
    resolveDiscovery = resolve;
  });

  const savedDelivered = [];
  const discoveryDelivered = [];
  const discoveryErrors = [];
  let currentWorkspaceId = "ws-core";

  const { savedPromise, backgroundPromise } = await executeRepositoriesSplitLoad({
    client: {
      async get(endpoint) {
        if (endpoint.startsWith("/api/v1/repositories?workspaceId=")) {
          return [
            { id: "r1", fullName: "rajpagare01/ForgeAI", name: "ForgeAI", defaultBranch: "main", isPrivate: false },
            { id: "r2", fullName: "rajpagare01/devcommand", name: "devcommand", defaultBranch: "main", isPrivate: true },
            { id: "r3", fullName: "rajpagare01/doc-svc", name: "doc-svc", defaultBranch: "main", isPrivate: false },
          ];
        }
        if (endpoint === "/api/v1/github/health") {
          return { configured: true, status: "HEALTHY" };
        }
        if (endpoint.startsWith("/api/v1/github/connection")) {
          return { workspaceId: "ws-core", installationStatus: "ACTIVE", connected: true };
        }
        if (endpoint.startsWith("/api/v1/repositories/available")) {
          return deferredDiscovery;
        }
        throw new Error(`Unexpected endpoint ${endpoint}`);
      },
    },
    scope,
    forceRefresh: true,
    callbacks: {
      isCurrent: () => currentWorkspaceId === "ws-core",
      onSavedRepositoriesReady: (repos) => savedDelivered.push(...repos),
      onSavedRepositoriesError: () => {},
      onHealthReady: () => {},
      onConnectionReady: () => {},
      onConnectionError: () => {},
      onDiscoveryReady: (avail) => discoveryDelivered.push(...avail),
      onDiscoveryError: (err) => discoveryErrors.push(err),
    },
  });

  // Saved rows must become available WITHOUT waiting for deferredDiscovery
  const savedRepos = await savedPromise;
  assert.equal(savedRepos.length, 3);
  assert.equal(savedDelivered.length, 3);
  assert.equal(discoveryDelivered.length, 0);

  // Simulate switching workspaces before delayed discovery completes -> stale discovery must be ignored
  currentWorkspaceId = "ws-other";
  resolveDiscovery([{ fullName: "rajpagare01/ForgeAI" }]);
  await backgroundPromise;
  assert.equal(discoveryDelivered.length, 0);

  // Failing discovery must still leave saved repositories rendered & usable and invoke onDiscoveryError
  workspaceCache.clearAll();
  currentWorkspaceId = "ws-core";
  const failedSavedDelivered = [];
  const failedDisc = await executeRepositoriesSplitLoad({
    client: {
      async get(endpoint) {
        if (endpoint.startsWith("/api/v1/repositories?workspaceId=")) {
          return [{ id: "r1", fullName: "rajpagare01/ForgeAI", name: "ForgeAI" }];
        }
        if (endpoint === "/api/v1/github/health") {
          return { configured: true, status: "HEALTHY" };
        }
        if (endpoint.startsWith("/api/v1/github/connection")) {
          return { workspaceId: "ws-core", installationStatus: "ACTIVE", connected: true };
        }
        if (endpoint.startsWith("/api/v1/repositories/available")) {
          throw new Error("GitHub discovery 504 timeout");
        }
        return [];
      },
    },
    scope,
    forceRefresh: true,
    callbacks: {
      isCurrent: () => true,
      onSavedRepositoriesReady: (repos) => failedSavedDelivered.push(...repos),
      onSavedRepositoriesError: () => {},
      onHealthReady: () => {},
      onConnectionReady: () => {},
      onConnectionError: () => {},
      onDiscoveryReady: () => {},
      onDiscoveryError: (err) => discoveryErrors.push(err),
    },
  });

  await failedDisc.savedPromise;
  await failedDisc.backgroundPromise;
  assert.equal(failedSavedDelivered.length, 1);
  assert.equal(discoveryErrors.length, 1);
  assert.match(discoveryErrors[0].message, /504 timeout/);
});

test("workspaceCache strictly isolates cached entries by user, organization, workspace, and project and invalidates cleanly", async () => {
  workspaceCache.clearAll();
  const user1Ws1 = buildTenantScope({ userId: "user-1", organizationId: "org-1", workspaceId: "ws-1" });
  const user2Ws1 = buildTenantScope({ userId: "user-2", organizationId: "org-1", workspaceId: "ws-1" });
  const user1Ws2 = buildTenantScope({ userId: "user-1", organizationId: "org-2", workspaceId: "ws-2" });

  let calls = 0;
  const r1 = await workspaceCache.getOrFetch(user1Ws1, "projects:list", async () => {
    calls += 1;
    return [{ id: "p-ws1" }];
  }, { ttlMs: 15_000 });
  const r1Cached = await workspaceCache.getOrFetch(user1Ws1, "projects:list", async () => {
    calls += 1;
    return [{ id: "should-not-hit" }];
  }, { ttlMs: 15_000 });

  assert.equal(r1.fromCache, false);
  assert.equal(r1Cached.fromCache, true);
  assert.equal(calls, 1);

  // Different user on same workspace must NOT see user-1 cached entry
  const rUser2 = await workspaceCache.getOrFetch(user2Ws1, "projects:list", async () => {
    calls += 1;
    return [{ id: "p-ws1-user2" }];
  }, { ttlMs: 15_000 });
  assert.equal(rUser2.fromCache, false);
  assert.equal(rUser2.data[0].id, "p-ws1-user2");

  // Different workspace/org must NOT see ws-1 cached entry
  const rWs2 = await workspaceCache.getOrFetch(user1Ws2, "projects:list", async () => {
    calls += 1;
    return [{ id: "p-ws2" }];
  }, { ttlMs: 15_000 });
  assert.equal(rWs2.fromCache, false);
  assert.equal(rWs2.data[0].id, "p-ws2");
  assert.equal(calls, 3);

  // Mutation invalidation clears ws-1 without disturbing ws-2
  workspaceCache.invalidateScope({ workspaceId: "ws-1" });
  assert.equal(workspaceCache.getCached(user1Ws1, "projects:list"), undefined);
  assert.equal(workspaceCache.getCached(user2Ws1, "projects:list"), undefined);
  assert.ok(workspaceCache.getCached(user1Ws2, "projects:list"));
});
