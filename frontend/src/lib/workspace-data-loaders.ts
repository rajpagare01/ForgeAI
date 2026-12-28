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
    isPrivate: typeof r.isPrivate === "boolean" ? r.isPrivate : null,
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
 * Streaming Overview loader:
 * Phase 1 resolves each core section (`projects`, `repositories`, `testRuns`, `aiHealth`)
 * independently as soon as its own response arrives so fast sections render immediately
 * without blocking behind a slow sibling service.
 * Phase 2 starts PR & commit report feeds immediately once `repositories` finishes.
 */
export async function executeOverviewSplitLoad(params: {
  client: HttpGetClient;
  scope: TenantCacheScope;
  forceRefresh?: boolean;
  isCurrent: () => boolean;
  onProjectsReady?: (items: any[]) => void;
  onProjectsError?: (err: any) => void;
  onRepositoriesReady?: (items: any[]) => void;
  onRepositoriesError?: (err: any) => void;
  onTestRunsReady?: (items: any[]) => void;
  onTestRunsError?: (err: any) => void;
  onAiHealthReady?: (healthy: boolean) => void;
  onCoreReady?: (core: {
    projects: { ok: boolean; items: any[]; error?: any };
    repositories: { ok: boolean; items: any[]; error?: any };
    testRuns: { ok: boolean; items: any[]; error?: any };
    aiHealthy: boolean | null;
  }) => void;
  onInsightsReady: (result: { openPrCount: number; insights: any[] }) => void;
  onInsightsError?: (err: any) => void;
}): Promise<{ corePromise: Promise<void>; backgroundPromise: Promise<void> }> {
  const {
    client,
    scope,
    forceRefresh = false,
    isCurrent,
    onProjectsReady,
    onProjectsError,
    onRepositoriesReady,
    onRepositoriesError,
    onTestRunsReady,
    onTestRunsError,
    onAiHealthReady,
    onCoreReady,
    onInsightsReady,
    onInsightsError,
  } = params;
  const wsId = scope.workspaceId;

  const projectsPromise = workspaceCache
    .getOrFetch<any[]>(
      scope,
      "projects:list",
      () => client.get<any[]>(wsId ? `/api/v1/projects?workspaceId=${wsId}` : "/api/v1/projects"),
      { ttlMs: 15_000, forceRefresh }
    )
    .then(
      (res) => {
        const items = Array.isArray(res.data) ? res.data : [];
        if (isCurrent()) {
          onProjectsReady?.(items);
        }
        return { ok: true as const, items };
      },
      (error) => {
        if (isCurrent()) {
          onProjectsError?.(error);
        }
        return { ok: false as const, items: [] as any[], error };
      }
    );

  const repositoriesPromise = workspaceCache
    .getOrFetch<any[]>(
      scope,
      "repositories:list",
      () => client.get<any[]>(wsId ? `/api/v1/repositories?workspaceId=${wsId}` : "/api/v1/repositories"),
      { ttlMs: 15_000, forceRefresh }
    )
    .then(
      (res) => {
        const items = Array.isArray(res.data) ? res.data : [];
        if (isCurrent()) {
          onRepositoriesReady?.(items);
        }
        return { ok: true as const, items };
      },
      (error) => {
        if (isCurrent()) {
          onRepositoriesError?.(error);
        }
        return { ok: false as const, items: [] as any[], error };
      }
    );

  const testRunsPromise = workspaceCache
    .getOrFetch<any[]>(
      scope,
      "test-runs:list",
      () => client.get<any[]>("/api/v1/test-runs"),
      { ttlMs: 15_000, forceRefresh }
    )
    .then(
      (res) => {
        const items = Array.isArray(res.data) ? res.data : [];
        if (isCurrent()) {
          onTestRunsReady?.(items);
        }
        return { ok: true as const, items };
      },
      (error) => {
        if (isCurrent()) {
          onTestRunsError?.(error);
        }
        return { ok: false as const, items: [] as any[], error };
      }
    );

  const aiHealthPromise = workspaceCache
    .getOrFetch<any>(
      { userId: null, organizationId: null, workspaceId: null },
      "ai:health",
      () => client.get<any>("/api/v1/ai/health"),
      { ttlMs: 20_000, forceRefresh }
    )
    .then(
      (res) => {
        const healthy = res.data?.status
          ? ["UP", "OK", "HEALTHY"].includes(String(res.data.status).toUpperCase())
          : false;
        if (isCurrent()) {
          onAiHealthReady?.(healthy);
        }
        return healthy;
      },
      () => {
        if (isCurrent()) {
          onAiHealthReady?.(false);
        }
        return false;
      }
    );

  const corePromise = Promise.all([
    projectsPromise,
    repositoriesPromise,
    testRunsPromise,
    aiHealthPromise,
  ]).then(([projects, repositories, testRuns, aiHealthy]) => {
    if (!isCurrent()) return;
    onCoreReady?.({
      projects,
      repositories,
      testRuns,
      aiHealthy,
    });
  });

  // Start insights as soon as repositoriesPromise settles — do NOT wait for slow testRuns or projects
  const backgroundPromise = repositoriesPromise.then(async (repoOutcome) => {
    const reposList = repoOutcome.items;
    if (!isCurrent()) return;
    if (!repoOutcome.ok) {
      onInsightsError?.(repoOutcome.error || new Error("Unable to load repositories for PR insights."));
      return;
    }
    if (!Array.isArray(reposList) || reposList.length === 0) {
      onInsightsReady({ openPrCount: 0, insights: [] });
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
      return {
        openPrs,
        items,
        hadSuccess: prRes.status === "fulfilled" || crRes.status === "fulfilled",
      };
    });

    const settled = await Promise.all(perRepoTasks);
    if (!isCurrent()) return;
    if (settled.every((part) => !part.hadSuccess)) {
      onInsightsError?.(new Error("Could not load PR or commit blast radius reports."));
      return;
    }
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

  return { corePromise, backgroundPromise };
}
