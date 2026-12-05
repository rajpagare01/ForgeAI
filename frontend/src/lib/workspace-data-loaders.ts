import { TenantCacheScope, workspaceCache } from "./workspace-cache";
import { GitHubHealth, GitHubConnectionResponse, Repository } from "../types";

export interface HttpGetClient {
  get<T = unknown>(endpoint: string): Promise<T>;
}

export function buildTenantScope(params: {
  userId?: string | null;
  organizationId?: string | null;
  workspaceId?: string | null;
  projectId?: string | null;
}): TenantCacheScope {
  return {
    userId: params.userId ?? null,
    organizationId: params.organizationId ?? null,
    workspaceId: params.workspaceId ?? null,
    projectId: params.projectId ?? null,
  };
}

export function mapSavedRepositories(rawList: any[]): Repository[] {
  if (!Array.isArray(rawList)) return [];
  return rawList.map((r) => ({
    id: r.id,
    organizationId: r.organizationId,
    workspaceId: r.workspaceId,
    scope: r.scope,
    name: r.name,
    fullName: r.fullName,
    defaultBranch: r.defaultBranch || "Unknown",
    isPrivate: r.isPrivate ?? false,
    webhookInstalled: r.webhookInstalled ?? true,
    openPullRequestsCount: r.openPullRequestsCount ?? 0,
    lastSyncAt: r.lastSyncedAt || "",
    lastSyncedAt: r.lastSyncedAt || null,
    syncStatus: r.syncStatus,
    syncOutcome: r.syncOutcome,
    latestObservedSha: r.latestObservedSha || null,
    latestIndexedSha: r.latestIndexedSha || null,
    lastError: r.lastError || null,
  }));
}

export interface RepositoriesSplitLoadCallbacks {
  isCurrent: () => boolean;
  onSavedRepositoriesReady: (repos: Repository[], meta: { fromCache: boolean }) => void;
  onSavedRepositoriesError: (err: any) => void;
  onHealthReady: (health: GitHubHealth) => void;
  onConnectionReady: (conn: GitHubConnectionResponse) => void;
  onConnectionError: (err: any) => void;
  onDiscoveryReady: (available: any[]) => void;
  onDiscoveryError: (err: any) => void;
}

/**
 * Decouples fast DB-saved workspace repositories from slow external GitHub
 * health, connection auto-onboarding, and repository discovery calls.
 * Saved rows render immediately once GET /api/v1/repositories resolves,
 * even if discovery takes 10+ seconds or fails.
 */
export async function executeRepositoriesSplitLoad(params: {
  client: HttpGetClient;
  scope: TenantCacheScope;
  forceRefresh?: boolean;
  callbacks: RepositoriesSplitLoadCallbacks;
}): Promise<{
  savedPromise: Promise<Repository[]>;
  backgroundPromise: Promise<void>;
}> {
  const { client, scope, forceRefresh = false, callbacks } = params;
  const wsId = scope.workspaceId;
  if (!wsId) {
    return {
      savedPromise: Promise.resolve([]),
      backgroundPromise: Promise.resolve(),
    };
  }

  // Track 1 (Critical Path): Authorized saved workspace repositories (DB-backed)
  const savedPromise = workspaceCache
    .getOrFetch<Repository[]>(
      scope,
      "repositories:list",
      async () => {
        const raw = await client.get<any[]>(`/api/v1/repositories?workspaceId=${wsId}`);
        return mapSavedRepositories(raw);
      },
      { ttlMs: 15_000, forceRefresh }
    )
    .then(({ data, fromCache }) => {
      if (callbacks.isCurrent()) {
        callbacks.onSavedRepositoriesReady(data, { fromCache });
      }
      return data;
    })
    .catch((err) => {
      if (callbacks.isCurrent()) {
        callbacks.onSavedRepositoriesError(err);
      }
      return [] as Repository[];
    });

  // Track 2 (Non-blocking background): GitHub health
  const healthPromise = client
    .get<GitHubHealth>("/api/v1/github/health")
    .then((health) => {
      if (callbacks.isCurrent()) {
        callbacks.onHealthReady(health);
      }
    })
    .catch((e: any) => {
      if (callbacks.isCurrent()) {
        callbacks.onHealthReady({
          configured: false,
          status: "UNREACHABLE",
          httpStatus: e?.status || undefined,
          message: e?.message || "GitHub health endpoint unreachable",
        });
      }
    });

  // Track 3 (Non-blocking background): GitHub App connection + conditional live discovery
  const connectionAndDiscoveryPromise = client
    .get<GitHubConnectionResponse>(
      `/api/v1/github/connection?workspaceId=${wsId}&lightweight=true`
    )
    .then(async (conn) => {
      if (!callbacks.isCurrent()) return;
      callbacks.onConnectionReady(conn);
      if (conn?.installationStatus === "ACTIVE") {
        try {
          const { data: avail } = await workspaceCache.getOrFetch<any[]>(
            scope,
            "github:available-repos",
            () => client.get<any[]>(`/api/v1/repositories/available?workspaceId=${wsId}`),
            { ttlMs: 30_000, forceRefresh }
          );
          if (callbacks.isCurrent()) {
            callbacks.onDiscoveryReady(Array.isArray(avail) ? avail : []);
          }
        } catch (discErr) {
          if (callbacks.isCurrent()) {
            callbacks.onDiscoveryError(discErr);
          }
        }
      } else {
        callbacks.onDiscoveryReady([]);
      }
    })
    .catch((connErr) => {
      if (callbacks.isCurrent()) {
        callbacks.onConnectionError(connErr);
      }
    });

  const backgroundPromise = Promise.allSettled([healthPromise, connectionAndDiscoveryPromise]).then(
    () => undefined
  );

  return { savedPromise, backgroundPromise };
}

/**
 * Parallel Overview loader:
 * Phase 1 resolves core tenant metrics (`projects`, `repositories`, `testRuns`) immediately
 * so dashboard cards are usable at max(DB queries).
 * Phase 2 resolves PR & commit report feeds concurrently across connected repos without
 * serial `for..of` waterfalls.
 */
export async function executeOverviewSplitLoad(params: {
  client: HttpGetClient;
  scope: TenantCacheScope;
  forceRefresh?: boolean;
  isCurrent: () => boolean;
  onCoreReady: (core: {
    projects: { ok: boolean; items: any[]; error?: any };
    repositories: { ok: boolean; items: any[]; error?: any };
    testRuns: { ok: boolean; items: any[]; error?: any };
    aiHealthy: boolean | null;
  }) => void;
  onInsightsReady: (result: { openPrCount: number; insights: any[] }) => void;
}): Promise<{ corePromise: Promise<void>; backgroundPromise: Promise<void> }> {
  const { client, scope, forceRefresh = false, isCurrent, onCoreReady, onInsightsReady } = params;
  const wsId = scope.workspaceId;

  const corePromise = Promise.allSettled([
    workspaceCache.getOrFetch<any[]>(
      scope,
      "projects:list",
      () => client.get<any[]>(wsId ? `/api/v1/projects?workspaceId=${wsId}` : "/api/v1/projects"),
      { ttlMs: 15_000, forceRefresh }
    ),
    workspaceCache.getOrFetch<any[]>(
      scope,
      "repositories:list",
      () => client.get<any[]>(wsId ? `/api/v1/repositories?workspaceId=${wsId}` : "/api/v1/repositories"),
      { ttlMs: 15_000, forceRefresh }
    ),
    workspaceCache.getOrFetch<any[]>(
      scope,
      "test-runs:list",
      () => client.get<any[]>("/api/v1/test-runs"),
      { ttlMs: 15_000, forceRefresh }
    ),
    workspaceCache.getOrFetch<any>(
      { userId: null, organizationId: null, workspaceId: null },
      "ai:health",
      () => client.get<any>("/api/v1/ai/health"),
      { ttlMs: 20_000, forceRefresh }
    ),
  ]).then(([projRes, repoRes, trRes, aiRes]) => {
    if (!isCurrent()) return [] as any[];
    const reposList =
      repoRes.status === "fulfilled" && Array.isArray(repoRes.value.data)
        ? repoRes.value.data
        : [];
    const aiHealthy =
      aiRes.status === "fulfilled"
        ? (aiRes.value.data?.status
            ? ["UP", "OK", "HEALTHY"].includes(String(aiRes.value.data.status).toUpperCase())
            : true)
        : false;

    onCoreReady({
      projects:
        projRes.status === "fulfilled"
          ? { ok: true, items: Array.isArray(projRes.value.data) ? projRes.value.data : [] }
          : { ok: false, items: [], error: projRes.reason },
      repositories:
        repoRes.status === "fulfilled"
          ? { ok: true, items: reposList }
          : { ok: false, items: [], error: repoRes.reason },
      testRuns:
        trRes.status === "fulfilled"
          ? { ok: true, items: Array.isArray(trRes.value.data) ? trRes.value.data : [] }
          : { ok: false, items: [], error: trRes.reason },
      aiHealthy,
    });
    return reposList;
  });

  const backgroundPromise = corePromise.then(async (reposList: any[]) => {
    if (!isCurrent() || !Array.isArray(reposList) || reposList.length === 0) {
      if (isCurrent()) {
        onInsightsReady({ openPrCount: 0, insights: [] });
      }
      return;
    }

    const perRepoTasks = reposList.map(async (r) => {
      const [prRes, crRes] = await Promise.allSettled([
        client.get<any[]>(`/api/v1/repositories/${r.id}/pull-requests`),
        client.get<any>(`/api/v1/ai/repositories/${r.id}/commit-reports?limit=5`),
      ]);
      let openPrs = 0;
      const items: any[] = [];
      if (prRes.status === "fulfilled" && Array.isArray(prRes.value)) {
        openPrs += prRes.value.filter(
          (p) => p.status === "OPEN" || p.state === "open"
        ).length;
        for (const p of prRes.value.slice(0, 3)) {
          items.push({
            pr: `#${p.number || p.prNumber}`,
            title: p.title || `PR #${p.number || p.prNumber}`,
            risk: p.riskLevel || "LOW",
            score: p.riskScore ? Math.round(p.riskScore) : 15,
            symbols: p.changedFilesCount || p.changedFiles || 1,
          });
        }
      }
      if (crRes.status === "fulfilled") {
        const reportList = Array.isArray(crRes.value)
          ? crRes.value
          : crRes.value?.reports || [];
        if (Array.isArray(reportList)) {
          for (const cr of reportList) {
            const totalIssues =
              (cr.security_issues || 0) + (cr.reliability_issues || 0);
            const findingsCount = Array.isArray(cr.findings)
              ? cr.findings.length
              : 0;
            items.push({
              pr: `Commit ${cr.commit_sha?.substring(0, 7) || "HEAD"}`,
              title: cr.commit_message || `Push on ${cr.ref || "branch"}`,
              risk:
                (cr.secrets_detected || 0) > 0
                  ? "CRITICAL"
                  : totalIssues > 0
                  ? "HIGH"
                  : "LOW",
              score: cr.risk_score
                ? Math.round(cr.risk_score)
                : (cr.secrets_detected || 0) > 0
                ? 95
                : totalIssues > 0
                ? 65
                : 10,
              symbols: findingsCount || 1,
            });
          }
        }
      }
      return { openPrs, items };
    });

    const settled = await Promise.all(perRepoTasks);
    if (!isCurrent()) return;
    let totalOpenPrs = 0;
    const allInsights: any[] = [];
    for (const part of settled) {
      totalOpenPrs += part.openPrs;
      allInsights.push(...part.items);
    }
    onInsightsReady({
      openPrCount: totalOpenPrs,
      insights: allInsights.slice(0, 5),
    });
  });

  return { corePromise: corePromise.then(() => undefined), backgroundPromise };
}
