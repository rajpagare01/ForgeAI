import test from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";

const {
  resolveProjectRepoSyncPresentation,
  classifyRepositoryConnectOutcome,
  summarizeBatchRepositoryConnectOutcome,
} = await import("../lib/repository-sync-helpers.ts");

const {
  deriveRepoSelectorViewState,
  executeWorkspaceScopedRepoLoad,
} = await import("../lib/repo-selector-state.ts");

const {
  resolveTestRunTimestamp,
  orderAndFilterTestRuns,
  hasRecentTestRunFailures,
  formatTestRunTimestamp,
} = await import("../lib/test-run-helpers.ts");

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
