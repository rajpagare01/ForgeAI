import test from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";

const {
  resolveProjectRepositoryTarget,
  verifyAndResolveProjectRepositoryTarget,
} = await import("../lib/project-repo-resolution.ts");

const {
  workspaceCache,
} = await import("../lib/workspace-cache.ts");

const {
  buildTenantScope,
  executeOverviewSplitLoad,
  mapSavedRepositories,
} = await import("../lib/workspace-data-loaders.ts");

const {
  mapAndSortRepositories,
  resolveRepositoryVisibilityPresentation,
} = await import("../lib/repo-selector-state.ts");

const {
  mapApiTestRunStatus,
  formatTestRunDisplayNumber,
  computeTestRunMetricsSummary,
  reconcileSelectedRepoFilter,
  orderAndFilterTestRuns,
} = await import("../lib/test-run-helpers.ts");

const {
  derivePatchValidationMetrics,
} = await import("../lib/patch-validation-display.ts");

// ---------------------------------------------------------------------------
// Finding 3: Project repository resolver enforces projectId & project-scoped verification
// ---------------------------------------------------------------------------

test("Finding 3: resolveProjectRepositoryTarget rejects foreign project links, loading state, row-id fallback, and unscoped legacy payloads", async () => {
  const workspaceRepos = [
    { id: "repo-1", fullName: "forgeai/core-api", defaultBranch: "main", workspaceId: "ws-core" },
    { id: "repo-2", fullName: "forgeai/web-app", defaultBranch: "main", workspaceId: "ws-core" },
  ];

  // 1. Stale link from project A must be rejected when resolving project B
  const crossProject = resolveProjectRepositoryTarget({
    projectId: "proj-B",
    projectLinks: [{ id: "link-1", projectId: "proj-A", repositoryId: "repo-1", repositoryName: "forgeai/core-api" }],
    projectLinksStatus: "ready",
    workspaceRepos,
  });
  assert.equal(crossProject.status, "INACCESSIBLE_OR_UNRESOLVED");
  assert.match(crossProject.errorMessage, /another project/i);

  // 2. Loading/idle links must never be misclassified as MISSING_LINK or resolved to workspaceRepos[0]
  for (const loadingStatus of ["idle", "loading"]) {
    const loadingRes = resolveProjectRepositoryTarget({
      projectId: "proj-B",
      projectLinks: [],
      projectLinksStatus: loadingStatus,
      workspaceRepos,
    });
    assert.equal(loadingRes.status, "INACCESSIBLE_OR_UNRESOLVED");
  }

  // 3. Legacy link with link.id matching a workspace repo ID but missing repositoryId must never match
  const rowIdCollision = resolveProjectRepositoryTarget({
    projectId: "proj-B",
    projectLinks: [{ id: "repo-1", projectId: "proj-B", repositoryId: null }],
    projectLinksStatus: "ready",
    workspaceRepos,
    verifiedProjectScoped: true,
  });
  assert.equal(rowIdCollision.status, "INACCESSIBLE_OR_UNRESOLVED");

  // 4. Legacy link lacking projectId without verifiedProjectScoped requires project-scoped API verification
  const unverifiedLegacy = resolveProjectRepositoryTarget({
    projectId: "proj-B",
    projectLinks: [{ id: "link-legacy", repositoryId: "repo-2", repositoryName: "forgeai/web-app" }],
    projectLinksStatus: "ready",
    workspaceRepos,
    verifiedProjectScoped: false,
  });
  assert.equal(unverifiedLegacy.status, "INACCESSIBLE_OR_UNRESOLVED");
  assert.equal(unverifiedLegacy.requiresScopeVerification, true);

  // 5. verifyAndResolveProjectRepositoryTarget verifies unscoped legacy links via project-scoped API
  let fetchedForProject = null;
  const verifiedOutcome = await verifyAndResolveProjectRepositoryTarget({
    projectId: "proj-B",
    projectLinks: [{ id: "link-legacy", repositoryId: "repo-2", repositoryName: "forgeai/web-app" }],
    projectLinksStatus: "ready",
    workspaceRepos,
    verifiedProjectScoped: false,
    fetchProjectScopedLinks: async (pid) => {
      fetchedForProject = pid;
      return [{ id: "link-verified", projectId: "proj-B", repositoryId: "repo-2", repositoryName: "forgeai/web-app" }];
    },
  });
  assert.equal(fetchedForProject, "proj-B");
  assert.equal(verifiedOutcome.resolution.status, "RESOLVED");
  if (verifiedOutcome.resolution.status === "RESOLVED") {
    assert.equal(verifiedOutcome.resolution.repository.id, "repo-2");
  }
});

// ---------------------------------------------------------------------------
// Finding 4: Overview streams each section independently with local error/Retry
// ---------------------------------------------------------------------------

test("Finding 4: executeOverviewSplitLoad streams fast sections and PR insights without waiting for slow test-runs", async () => {
  workspaceCache.clearAll();
  const scope = buildTenantScope({ userId: "u-1", organizationId: "org-1", workspaceId: "ws-1" });
  const events = [];

  let releaseTestRuns;
  const deferredTestRuns = new Promise((resolve) => {
    releaseTestRuns = resolve;
  });

  const { corePromise, backgroundPromise } = await executeOverviewSplitLoad({
    client: {
      async get(endpoint) {
        if (endpoint.startsWith("/api/v1/projects")) return [{ id: "p1", key: "CORE" }];
        if (endpoint.startsWith("/api/v1/repositories?workspaceId=")) return [{ id: "r1", fullName: "org/core" }];
        if (endpoint === "/api/v1/test-runs") return deferredTestRuns;
        if (endpoint === "/api/v1/ai/health") return { status: "UP" };
        if (endpoint.includes("/pull-requests")) return [{ number: 5, title: "Fix cache", status: "OPEN" }];
        if (endpoint.includes("/commit-reports")) return { reports: [] };
        throw new Error(`Unexpected endpoint: ${endpoint}`);
      },
    },
    scope,
    isCurrent: () => true,
    onProjectsReady: (items) => events.push(`projects:${items.length}`),
    onRepositoriesReady: (items) => events.push(`repos:${items.length}`),
    onTestRunsReady: (items) => events.push(`testRuns:${items.length}`),
    onAiHealthReady: (ok) => events.push(`aiHealth:${ok}`),
    onInsightsReady: ({ openPrCount }) => events.push(`insights:${openPrCount}`),
  });

  // Insights depend only on repositoriesPromise, so BOTH core fast sections and insights settle BEFORE deferredTestRuns!
  await backgroundPromise;
  assert.ok(events.includes("projects:1"));
  assert.ok(events.includes("repos:1"));
  assert.ok(events.includes("insights:1"));
  assert.ok(!events.some((e) => e.startsWith("testRuns:")), "testRuns must still be pending");

  releaseTestRuns([{ id: "tr-1", status: "PASSED" }]);
  await corePromise;
  assert.ok(events.includes("testRuns:1"));

  const overviewSrc = fs.readFileSync(path.resolve(process.cwd(), "src/app/(dashboard)/page.tsx"), "utf8");
  assert.match(overviewSrc, /retryProjectsSection/);
  assert.match(overviewSrc, /retryRepositoriesSection/);
  assert.match(overviewSrc, /retryTestRunsSection/);
  assert.match(overviewSrc, /retryInsightsSection/);
});

// ---------------------------------------------------------------------------
// Finding 5: Workspace cache epoch prevents stale overwrite after invalidation/forceRefresh/clearAll
// ---------------------------------------------------------------------------

test("Finding 5: workspaceCache epoch guards prevent stale responses from overwriting newer refreshes or invalidated scopes", async () => {
  workspaceCache.clearAll();
  const scope = buildTenantScope({ userId: "u-1", organizationId: "org-1", workspaceId: "ws-1", projectId: "p-1" });
  const otherUserScope = buildTenantScope({ userId: "u-2", organizationId: "org-1", workspaceId: "ws-1", projectId: "p-1" });

  let resolveStale;
  const stalePromise = workspaceCache.getOrFetch(
    scope,
    "projects:list",
    () => new Promise((resolve) => { resolveStale = resolve; }),
    { ttlMs: 15_000 }
  );

  // Invalidate matching scope while stale fetch is in flight -> stale write must not repopulate cache
  workspaceCache.invalidateScope({ userId: "u-1", organizationId: "org-1", workspaceId: "ws-1", resourcePrefixes: ["projects:"] });

  let resolveFresh;
  const freshPromise = workspaceCache.getOrFetch(
    scope,
    "projects:list",
    () => new Promise((resolve) => { resolveFresh = resolve; }),
    { ttlMs: 15_000, forceRefresh: true }
  );

  // Newer completes first, older resolves afterwards -> newer value MUST remain cached!
  resolveFresh([{ id: "fresh-proj" }]);
  await freshPromise;
  resolveStale([{ id: "stale-proj" }]);
  await stalePromise;

  assert.deepEqual(workspaceCache.getCached(scope, "projects:list"), [{ id: "fresh-proj" }]);

  // Also test clearAll (e.g. logout / workspace switch) prevents any in-flight write-back
  let resolvePreLogout;
  const preLogoutFetch = workspaceCache.getOrFetch(
    otherUserScope,
    "repositories:list",
    () => new Promise((resolve) => { resolvePreLogout = resolve; }),
    { ttlMs: 15_000 }
  );
  workspaceCache.clearAll();
  resolvePreLogout([{ id: "leaked-repo" }]);
  await preLogoutFetch;
  assert.equal(workspaceCache.getCached(otherUserScope, "repositories:list"), undefined);
});

// ---------------------------------------------------------------------------
// Findings 6, 10, 12, 13, 14: Test Run truthfulness, pass rate, decoupling, runNumber
// ---------------------------------------------------------------------------

test("Findings 6 & 10: mapApiTestRunStatus preserves CANCELLED, SKIPPED, NEUTRAL, UNVERIFIED instead of forcing PASSED", () => {
  assert.equal(mapApiTestRunStatus({ status: "CANCELLED", conclusion: "cancelled" }), "CANCELLED");
  assert.equal(mapApiTestRunStatus({ status: "COMPLETED", conclusion: "cancelled" }), "CANCELLED");
  assert.equal(mapApiTestRunStatus({ status: "SKIPPED", conclusion: "skipped" }), "SKIPPED");
  assert.equal(mapApiTestRunStatus({ status: "COMPLETED", conclusion: "skipped" }), "SKIPPED");
  assert.equal(mapApiTestRunStatus({ status: "NEUTRAL", conclusion: "neutral" }), "NEUTRAL");
  assert.equal(mapApiTestRunStatus({ status: "COMPLETED", conclusion: "neutral" }), "NEUTRAL");
  assert.equal(mapApiTestRunStatus({ status: "COMPLETED", conclusion: null }), "UNVERIFIED");
  assert.equal(mapApiTestRunStatus({ status: "COMPLETED", conclusion: "stale" }), "UNVERIFIED");
  assert.equal(mapApiTestRunStatus({ status: "COMPLETED", conclusion: "action_required" }), "FAILED");
  assert.equal(mapApiTestRunStatus({ status: "COMPLETED", conclusion: "success" }), "PASSED");
  assert.equal(mapApiTestRunStatus({ status: "PASSED", conclusion: null }), "PASSED");
  assert.equal(mapApiTestRunStatus({ status: "PASSED", conclusion: "skipped" }), "SKIPPED");
});

test("Finding 12: computeTestRunMetricsSummary avoids false 100.0% pass rate and All Suites Green on empty/pending/cancelled/unverified runs", () => {
  const empty = computeTestRunMetricsSummary([]);
  assert.equal(empty.passRateDisplay, "N/A");
  assert.equal(empty.passRatePercent, null);
  assert.equal(empty.bannerState, "NO_RUNS");
  assert.equal(empty.bannerLabel, "No runs yet");

  const pendingOnly = computeTestRunMetricsSummary([
    { id: "1", status: "QUEUED", durationMs: 0 },
    { id: "2", status: "RUNNING", durationMs: 0 },
  ]);
  assert.equal(pendingOnly.passRateDisplay, "N/A");
  assert.equal(pendingOnly.bannerState, "PENDING");
  assert.notEqual(pendingOnly.bannerState, "ALL_GREEN");

  const cancelledLatest = computeTestRunMetricsSummary([
    { id: "2", status: "CANCELLED", runNumber: 42, durationMs: 1000 },
    { id: "1", status: "PASSED", runNumber: 41, durationMs: 2000 },
  ]);
  assert.equal(cancelledLatest.passRateDisplay, "100.0%"); // 1 passed / 1 verified
  assert.equal(cancelledLatest.bannerState, "CANCELLED_OR_UNVERIFIED");
  assert.equal(cancelledLatest.bannerLabel, "Latest Run Cancelled");

  const mixedVerified = computeTestRunMetricsSummary([
    { id: "1", status: "PASSED", durationMs: 1000 },
    { id: "2", status: "FAILED", durationMs: 1000 },
    { id: "3", status: "SKIPPED", durationMs: 0 },
    { id: "4", status: "CANCELLED", durationMs: 0 },
  ]);
  // Pass rate counts ONLY PASSED + FAILED -> 1 / 2 = 50.0%
  assert.equal(mixedVerified.verifiedRuns, 2);
  assert.equal(mixedVerified.passRateDisplay, "50.0%");
  assert.equal(mixedVerified.bannerState, "REGRESSIONS");
});

test("Findings 13 & 14: reconcileSelectedRepoFilter preserves selection while repos load, and runNumber formatting is consistent regardless of filter", () => {
  assert.equal(reconcileSelectedRepoFilter("repo-r2", [], false), "repo-r2");
  assert.equal(reconcileSelectedRepoFilter("repo-r2", [{ id: "repo-r2" }], true), "repo-r2");
  assert.equal(reconcileSelectedRepoFilter("repo-r2", [{ id: "repo-r1" }], true), "ALL");

  const run42 = { id: "aaaa1111-2222-3333-4444-555566667777", runNumber: 42, workflowRunId: 999888, status: "PASSED", startedAt: "2026-12-01T10:00:00Z" };
  const run17 = { id: "bbbb1111-2222-3333-4444-555566667777", runNumber: 17, workflowRunId: 999777, status: "CANCELLED", startedAt: "2026-11-30T10:00:00Z" };

  assert.equal(formatTestRunDisplayNumber(run42), "#42");
  assert.equal(formatTestRunDisplayNumber({ workflowRunId: 123456789, id: "x" }), "WF-456789");

  const filtered = orderAndFilterTestRuns([run17, run42], "ALL");
  assert.equal(formatTestRunDisplayNumber(filtered[0]), "#42");
  assert.equal(formatTestRunDisplayNumber(filtered[1]), "#17");

  const testRunsPageSrc = fs.readFileSync(path.resolve(process.cwd(), "src/app/(dashboard)/test-runs/page.tsx"), "utf8");
  assert.doesNotMatch(testRunsPageSrc, /filteredRuns\.length\s*-\s*idx/);
  assert.doesNotMatch(testRunsPageSrc, /:\s*"100\.0"/);
});

// ---------------------------------------------------------------------------
// Finding 7: Repository visibility preserves Private / Public / Unknown (boolean | null)
// ---------------------------------------------------------------------------

test("Finding 7: Repository visibility preserves null as Unknown rather than coercing to Public or Private", () => {
  const savedMapped = mapSavedRepositories([
    { id: "r1", name: "a", fullName: "org/a", isPrivate: true },
    { id: "r2", name: "b", fullName: "org/b", isPrivate: false },
    { id: "r3", name: "c", fullName: "org/c", isPrivate: null },
    { id: "r4", name: "d", fullName: "org/d" },
  ]);
  assert.equal(savedMapped[0].isPrivate, true);
  assert.equal(savedMapped[1].isPrivate, false);
  assert.equal(savedMapped[2].isPrivate, null);
  assert.equal(savedMapped[3].isPrivate, null);

  const sorted = mapAndSortRepositories([{ id: "r4", name: "d", fullName: "org/d" }]);
  assert.equal(sorted[0].isPrivate, null);

  assert.deepEqual(resolveRepositoryVisibilityPresentation(true), { state: "PRIVATE", label: "Private" });
  assert.deepEqual(resolveRepositoryVisibilityPresentation(false), { state: "PUBLIC", label: "Public" });
  assert.deepEqual(resolveRepositoryVisibilityPresentation(null), { state: "UNKNOWN", label: "Unknown" });
  assert.deepEqual(resolveRepositoryVisibilityPresentation(undefined), { state: "UNKNOWN", label: "Unknown" });
});

// ---------------------------------------------------------------------------
// Frontend Sprint Hardening Regressions (Role Fallback, Patch Display, Mermaid/DOMPurify)
// ---------------------------------------------------------------------------

test("Frontend hardening: auth-context never falls back to ROLE_ADMIN and patch validation reflects failure state", () => {
  const authCtxSrc = fs.readFileSync(path.resolve(process.cwd(), "src/lib/auth-context.tsx"), "utf8");
  assert.doesNotMatch(authCtxSrc, /\|\|\s*\[\s*"ROLE_ADMIN"\s*\]/);

  const viewerSrc = fs.readFileSync(path.resolve(process.cwd(), "src/components/ai/MarkdownMermaidViewer.tsx"), "utf8");
  assert.doesNotMatch(viewerSrc, /cdn\.jsdelivr\.net/);
  assert.doesNotMatch(viewerSrc, /new Function\(/);
  assert.match(viewerSrc, /DOMPurify\.sanitize\(/);
  assert.match(viewerSrc, /USE_PROFILES:\s*\{\s*svg:\s*true,\s*svgFilters:\s*true\s*\}/);

  const aiInsightsSrc = fs.readFileSync(path.resolve(process.cwd(), "src/app/(dashboard)/ai-insights/page.tsx"), "utf8");
  assert.match(aiInsightsSrc, /derivePatchValidationMetrics\(validationResult\)/);
  assert.doesNotMatch(aiInsightsSrc, /AST Valid:\s*<strong className="text-emerald-400">Yes<\/strong>/);
  assert.doesNotMatch(aiInsightsSrc, /Secrets Detected:\s*<strong className="text-emerald-400">0<\/strong>/);

  const failedAstAndSecret = derivePatchValidationMetrics({
    valid: false,
    error: "Suspected raw secret detected",
    details: { syntax_valid: false, secrets_detected: 2, applied_hunks: 1, changed_lines: 3 },
  });
  assert.equal(failedAstAndSecret.astValidLabel, "No");
  assert.equal(failedAstAndSecret.astValidClassName, "text-rose-400");
  assert.equal(failedAstAndSecret.secretsLabel, "2");
  assert.equal(failedAstAndSecret.secretsClassName, "text-rose-400");

  const failedWithoutCounts = derivePatchValidationMetrics({
    valid: false,
    error: "AST parse failure",
    details: { applied_hunks: 1, changed_lines: 2 },
  });
  assert.equal(failedWithoutCounts.astValidLabel, "No");
  assert.equal(failedWithoutCounts.secretsLabel, "N/A");

  const passed = derivePatchValidationMetrics({
    valid: true,
    details: { syntax_valid: true, applied_hunks: 1, changed_lines: 2 },
  });
  assert.equal(passed.astValidLabel, "Yes");
  assert.equal(passed.astValidClassName, "text-emerald-400");
  assert.equal(passed.secretsLabel, "0");
  assert.equal(passed.secretsClassName, "text-emerald-400");
});
