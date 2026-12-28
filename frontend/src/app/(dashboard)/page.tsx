"use client";

import React, { useState, useEffect, useCallback } from "react";
import Link from "next/link";
import { useTenant } from "@/lib/tenant-context";
import { useAuth } from "@/lib/auth-context";
import { apiClient, formatUserError } from "@/lib/api-client";
import { subscribeGatewayHealth } from "@/lib/gateway-health";
import { workspaceCache } from "@/lib/workspace-cache";
import { buildTenantScope, executeOverviewSplitLoad } from "@/lib/workspace-data-loaders";
import {
  FolderGit2,
  GitPullRequest,
  CheckCircle2,
  Radio,
  ArrowRight,
  ShieldCheck,
  Plus,
  GitCommit,
  Layers,
  Activity,
  RefreshCw,
} from "lucide-react";
import { Card, CardTitle, CardDescription } from "@/components/ui/card";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { EmptyState } from "@/components/ui/empty-state";
import { ErrorBanner } from "@/components/ui/error-banner";
import { CardListSkeleton, Skeleton } from "@/components/ui/skeleton";

interface InsightItem {
  pr: string;
  title: string;
  risk: string;
  score: number;
  symbols: number;
}

interface ConnectedRepoSummary {
  id: string;
  fullName?: string;
  name?: string;
  defaultBranch?: string;
  syncStatus?: string;
  webhookInstalled?: boolean;
}

type SectionStatus = "loading" | "ready" | "error";

export default function OverviewDashboardPage() {
  const { currentOrg, activeWorkspace, isLoading: isTenantLoading } = useTenant();
  const { user } = useAuth();
  const overviewSeqRef = React.useRef(0);
  const activeWorkspaceIdRef = React.useRef<string | null>(activeWorkspace?.id ?? null);

  const [projectCount, setProjectCount] = useState<number>(0);
  const [projectsStatus, setProjectsStatus] = useState<SectionStatus>("loading");
  const [projectsError, setProjectsError] = useState<string | null>(null);

  const [repoCount, setRepoCount] = useState<number>(0);
  const [connectedRepos, setConnectedRepos] = useState<ConnectedRepoSummary[]>([]);
  const [reposStatus, setReposStatus] = useState<SectionStatus>("loading");
  const [reposError, setReposError] = useState<string | null>(null);

  const [testRunCount, setTestRunCount] = useState<number>(0);
  const [testRunsStatus, setTestRunsStatus] = useState<SectionStatus>("loading");
  const [testRunsError, setTestRunsError] = useState<string | null>(null);

  const [prCount, setPrCount] = useState<number>(0);
  const [recentInsights, setRecentInsights] = useState<InsightItem[]>([]);
  const [insightsStatus, setInsightsStatus] = useState<SectionStatus>("loading");
  const [insightsError, setInsightsError] = useState<string | null>(null);

  const [serviceHealth, setServiceHealth] = useState<{
    gateway: boolean | null;
    identity: boolean | null;
    sourceControl: boolean | null;
    testing: boolean | null;
    ai: boolean | null;
    project: boolean | null;
  }>({
    gateway: null,
    identity: null,
    sourceControl: null,
    testing: null,
    ai: null,
    project: null,
  });

  useEffect(() => {
    const gatewayBase = apiClient.getBaseUrl();
    return subscribeGatewayHealth(gatewayBase, (online) => {
      setServiceHealth((prev) => ({
        ...prev,
        gateway: online,
        identity: online,
      }));
    });
  }, []);

  const currentOrgId =
    activeWorkspace?.type === "ORGANIZATION"
      ? (currentOrg?.id ?? activeWorkspace.organizationId ?? null)
      : null;

  const getActiveScope = useCallback(
    () =>
      buildTenantScope({
        userId: user?.id ?? null,
        organizationId: currentOrgId,
        workspaceId: activeWorkspace?.id ?? null,
      }),
    [user?.id, currentOrgId, activeWorkspace?.id]
  );

  // Immediately clear stale workspace counts and state on workspace/user transition
  useEffect(() => {
    const nextWsId = activeWorkspace?.id ?? null;
    if (activeWorkspaceIdRef.current !== nextWsId) {
      activeWorkspaceIdRef.current = nextWsId;
      overviewSeqRef.current += 1;
      setProjectCount(0);
      setRepoCount(0);
      setConnectedRepos([]);
      setTestRunCount(0);
      setPrCount(0);
      setRecentInsights([]);
      setProjectsStatus("loading");
      setProjectsError(null);
      setReposStatus("loading");
      setReposError(null);
      setTestRunsStatus("loading");
      setTestRunsError(null);
      setInsightsStatus("loading");
      setInsightsError(null);
      setServiceHealth((prev) => ({
        gateway: prev.gateway,
        identity: prev.identity,
        sourceControl: null,
        testing: null,
        ai: null,
        project: null,
      }));
    }
  }, [activeWorkspace?.id, user?.id]);

  const loadOverview = useCallback(
    (forceRefresh = false) => {
      if (isTenantLoading || !activeWorkspace?.id) return () => {};
      let isMounted = true;
      const wsId = activeWorkspace.id;
      const seq = ++overviewSeqRef.current;
      const scope = getActiveScope();
      const isCurrent = () =>
        isMounted && overviewSeqRef.current === seq && activeWorkspaceIdRef.current === wsId;

      setProjectsStatus("loading");
      setProjectsError(null);
      setReposStatus("loading");
      setReposError(null);
      setTestRunsStatus("loading");
      setTestRunsError(null);
      setInsightsStatus("loading");
      setInsightsError(null);

      executeOverviewSplitLoad({
        client: apiClient,
        scope,
        forceRefresh,
        isCurrent,
        onProjectsReady: (items) => {
          setServiceHealth((prev) => ({ ...prev, project: true }));
          setProjectCount(items.length);
          setProjectsStatus("ready");
          setProjectsError(null);
        },
        onProjectsError: (err) => {
          setServiceHealth((prev) => ({ ...prev, project: false }));
          setProjectsStatus("error");
          setProjectsError(formatUserError(err, "Unable to load projects."));
        },
        onRepositoriesReady: (items) => {
          setServiceHealth((prev) => ({ ...prev, sourceControl: true }));
          setConnectedRepos(items as ConnectedRepoSummary[]);
          setRepoCount(items.length);
          setReposStatus("ready");
          setReposError(null);
        },
        onRepositoriesError: (err) => {
          setServiceHealth((prev) => ({ ...prev, sourceControl: false }));
          setReposStatus("error");
          setReposError(formatUserError(err, "Unable to load connected repositories."));
        },
        onTestRunsReady: (items) => {
          setServiceHealth((prev) => ({ ...prev, testing: true }));
          setTestRunCount(items.length);
          setTestRunsStatus("ready");
          setTestRunsError(null);
        },
        onTestRunsError: (err) => {
          setServiceHealth((prev) => ({ ...prev, testing: false }));
          setTestRunsStatus("error");
          setTestRunsError(formatUserError(err, "Unable to load test runs."));
        },
        onAiHealthReady: (healthy) => {
          setServiceHealth((prev) => ({ ...prev, ai: healthy }));
        },
        onInsightsReady: ({ openPrCount, insights }) => {
          setPrCount(openPrCount);
          setRecentInsights(insights as InsightItem[]);
          setInsightsStatus("ready");
          setInsightsError(null);
        },
        onInsightsError: (err) => {
          setInsightsStatus("error");
          setInsightsError(formatUserError(err, "Unable to load PR blast radius feed."));
        },
      }).catch((err) => {
        console.warn("Failed to load dashboard statistics:", err);
      });

      return () => {
        isMounted = false;
      };
    },
    [isTenantLoading, activeWorkspace?.id, getActiveScope]
  );

  useEffect(() => {
    return loadOverview(false);
  }, [loadOverview]);

  const retryProjectsSection = async () => {
    if (!activeWorkspace?.id) return;
    const seq = overviewSeqRef.current;
    const wsId = activeWorkspace.id;
    setProjectsStatus("loading");
    setProjectsError(null);
    try {
      const res = await workspaceCache.getOrFetch<unknown[]>(
        getActiveScope(),
        "projects:list",
        () => apiClient.get<unknown[]>(`/api/v1/projects?workspaceId=${wsId}`),
        { ttlMs: 15_000, forceRefresh: true }
      );
      if (overviewSeqRef.current !== seq || activeWorkspaceIdRef.current !== wsId) return;
      const items = Array.isArray(res.data) ? res.data : [];
      setProjectCount(items.length);
      setProjectsStatus("ready");
      setServiceHealth((prev) => ({ ...prev, project: true }));
    } catch (err) {
      if (overviewSeqRef.current !== seq || activeWorkspaceIdRef.current !== wsId) return;
      setProjectsStatus("error");
      setProjectsError(formatUserError(err, "Unable to load projects."));
      setServiceHealth((prev) => ({ ...prev, project: false }));
    }
  };

  const retryRepositoriesSection = async () => {
    if (!activeWorkspace?.id) return;
    const seq = overviewSeqRef.current;
    const wsId = activeWorkspace.id;
    setReposStatus("loading");
    setReposError(null);
    try {
      const res = await workspaceCache.getOrFetch<ConnectedRepoSummary[]>(
        getActiveScope(),
        "repositories:list",
        () => apiClient.get<ConnectedRepoSummary[]>(`/api/v1/repositories?workspaceId=${wsId}`),
        { ttlMs: 15_000, forceRefresh: true }
      );
      if (overviewSeqRef.current !== seq || activeWorkspaceIdRef.current !== wsId) return;
      const items = Array.isArray(res.data) ? res.data : [];
      setConnectedRepos(items);
      setRepoCount(items.length);
      setReposStatus("ready");
      setServiceHealth((prev) => ({ ...prev, sourceControl: true }));
    } catch (err) {
      if (overviewSeqRef.current !== seq || activeWorkspaceIdRef.current !== wsId) return;
      setReposStatus("error");
      setReposError(formatUserError(err, "Unable to load connected repositories."));
      setServiceHealth((prev) => ({ ...prev, sourceControl: false }));
    }
  };

  const retryTestRunsSection = async () => {
    if (!activeWorkspace?.id) return;
    const seq = overviewSeqRef.current;
    const wsId = activeWorkspace.id;
    setTestRunsStatus("loading");
    setTestRunsError(null);
    try {
      const res = await workspaceCache.getOrFetch<unknown[]>(
        getActiveScope(),
        "test-runs:list",
        () => apiClient.get<unknown[]>("/api/v1/test-runs"),
        { ttlMs: 15_000, forceRefresh: true }
      );
      if (overviewSeqRef.current !== seq || activeWorkspaceIdRef.current !== wsId) return;
      const items = Array.isArray(res.data) ? res.data : [];
      setTestRunCount(items.length);
      setTestRunsStatus("ready");
      setServiceHealth((prev) => ({ ...prev, testing: true }));
    } catch (err) {
      if (overviewSeqRef.current !== seq || activeWorkspaceIdRef.current !== wsId) return;
      setTestRunsStatus("error");
      setTestRunsError(formatUserError(err, "Unable to load test runs."));
      setServiceHealth((prev) => ({ ...prev, testing: false }));
    }
  };

  const retryInsightsSection = () => {
    loadOverview(true);
  };

  const metrics = [
    {
      title: "Governed Projects",
      value: projectCount,
      subtext: "Active in current tenant",
      status: projectsStatus,
      error: projectsError,
      onRetry: retryProjectsSection,
      indicator:
        projectsStatus === "loading"
          ? "Loading..."
          : projectsStatus === "error"
            ? "Load failed"
            : projectCount > 0
              ? "Synchronized"
              : "None initialized",
      icon: FolderGit2,
      href: "/projects",
    },
    {
      title: "Connected Repositories",
      value: repoCount,
      subtext: "GitHub App webhooks active",
      status: reposStatus,
      error: reposError,
      onRetry: retryRepositoriesSection,
      indicator:
        reposStatus === "loading"
          ? "Loading..."
          : reposStatus === "error"
            ? "Load failed"
            : repoCount > 0
              ? "Real-time delivery"
              : "Pending setup",
      icon: Radio,
      href: "/repositories",
    },
    {
      title: "Test Ingestions",
      value: testRunCount,
      subtext: "Deterministic verification runs",
      status: testRunsStatus,
      error: testRunsError,
      onRetry: retryTestRunsSection,
      indicator:
        testRunsStatus === "loading"
          ? "Loading..."
          : testRunsStatus === "error"
            ? "Load failed"
            : testRunCount > 0
              ? "Suites ingested"
              : "Awaiting suites",
      icon: CheckCircle2,
      href: "/test-runs",
    },
    {
      title: "Open Pull Requests",
      value: prCount,
      subtext: "Blast radius monitored",
      status: insightsStatus,
      error: insightsError,
      onRetry: retryInsightsSection,
      indicator:
        insightsStatus === "loading"
          ? "Scanning PRs..."
          : insightsStatus === "error"
            ? "Feed unavailable"
            : "Live PR telemetry",
      icon: GitPullRequest,
      href: "/ai-insights",
    },
  ];

  const systemChecks = [
    serviceHealth.gateway,
    serviceHealth.identity,
    serviceHealth.sourceControl,
    serviceHealth.testing,
    serviceHealth.ai,
    serviceHealth.project,
  ];
  const isProbing = systemChecks.every((healthy) => healthy === null);
  const healthyCount = systemChecks.filter((healthy) => healthy === true).length;
  const allHealthy = !isProbing && healthyCount === systemChecks.length;

  return (
    <div className="space-y-5">
      {/* Context Top Bar */}
      <div className="relative rounded-lg border border-[#1C1C21] bg-[#0E0E11] p-4 sm:p-5 hairline-highlight">
        <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4">
          <div className="space-y-1.5 min-w-0">
            <div className="flex flex-wrap items-center gap-2">
              <Badge variant="outline" className="font-mono text-[10px]">
                TENANT: {currentOrg?.slug || activeWorkspace?.name || "PERSONAL"}
              </Badge>
              <span className="text-[11px] text-zinc-300 flex items-center gap-1.5 font-medium">
                <ShieldCheck className="h-3.5 w-3.5 text-emerald-400" />
                Zero-Trust Policy Enforced
              </span>
            </div>
            <h1 className="text-lg sm:text-xl font-semibold tracking-tight text-zinc-100">
              Welcome back, {user?.fullName || "Lead Architect"}
            </h1>
            <p className="text-xs text-zinc-400 max-w-2xl leading-relaxed">
              Continuous delivery verification active for{" "}
              <strong className="text-zinc-200">{currentOrg?.name || activeWorkspace?.name || "Workspace"}</strong>.
              Correlating requirements, engineering tasks, GitHub commits, test runs, and semantic blast radii.
            </p>
          </div>

          <div className="flex flex-wrap items-center gap-2 shrink-0">
            <Link href="/projects">
              <Button size="sm" className="h-8 gap-1.5 text-xs">
                <Plus className="h-3.5 w-3.5" />
                New Project
              </Button>
            </Link>
            <Link href="/traceability">
              <Button variant="outline" size="sm" className="h-8 gap-1.5 text-xs">
                <Layers className="h-3.5 w-3.5" />
                Traceability
              </Button>
            </Link>
            <Button
              variant="ghost"
              size="icon"
              onClick={() => loadOverview(true)}
              aria-label="Refresh overview metrics"
              title="Refresh overview metrics"
              className="h-8 w-8 border border-[#26262C]"
            >
              <RefreshCw
                className={`h-3.5 w-3.5 ${
                  projectsStatus === "loading" || reposStatus === "loading" ? "animate-spin" : ""
                }`}
              />
            </Button>
          </div>
        </div>
      </div>

      {/* 4-Column Metric Strip */}
      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-3">
        {metrics.map((metric) => {
          const Icon = metric.icon;
          const isLoadingCard = metric.status === "loading" && metric.value === 0;
          return (
            <Card
              key={metric.title}
              className="p-4 border-[#1C1C21] bg-[#0E0E11] hairline-highlight flex flex-col justify-between"
            >
              <div>
                <div className="flex items-center justify-between pb-2">
                  <Link
                    href={metric.href}
                    className="text-xs font-medium text-zinc-300 hover:text-white transition-colors"
                  >
                    {metric.title}
                  </Link>
                  <Icon className="h-3.5 w-3.5 text-zinc-400" aria-hidden="true" />
                </div>
                {isLoadingCard ? (
                  <Skeleton className="h-7 w-14 my-0.5" />
                ) : (
                  <div className="text-2xl font-semibold text-zinc-100 font-mono tabular-nums tracking-tight">
                    {metric.status === "error" && metric.value === 0 ? "—" : metric.value}
                  </div>
                )}
                <p className="text-[11px] text-zinc-400 mt-1">{metric.subtext}</p>
              </div>
              <div className="mt-2.5 pt-2 border-t border-[#1C1C21] flex items-center justify-between gap-2 text-[11px] text-zinc-300 font-mono">
                <span className="flex items-center gap-1.5 truncate">
                  <span
                    className={`h-1.5 w-1.5 shrink-0 rounded-full ${
                      metric.status === "error"
                        ? "bg-rose-400"
                        : metric.status === "loading"
                          ? "bg-amber-400 animate-pulse"
                          : "bg-emerald-400"
                    }`}
                  />
                  <span className="truncate">{metric.indicator}</span>
                </span>
                {metric.status === "error" && (
                  <button
                    type="button"
                    onClick={() => void metric.onRetry()}
                    className="text-rose-300 hover:text-rose-200 underline focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-rose-400 rounded cursor-pointer shrink-0"
                  >
                    Retry
                  </button>
                )}
              </div>
            </Card>
          );
        })}
      </div>

      {/* Traceability Spine Callout */}
      <div className="relative rounded-lg border border-[#1C1C21] bg-[#0E0E11] p-4 sm:p-5 hairline-highlight">
        <div className="flex flex-col lg:flex-row items-start lg:items-center justify-between gap-4">
          <div className="space-y-2 max-w-2xl">
            <div className="flex flex-wrap items-center gap-2">
              <Badge variant="outline" className="font-mono text-[10px]">
                CONTINUOUS LINEAGE
              </Badge>
              <span className="text-xs text-zinc-400">Deterministic Requirement-to-Commit Traceability</span>
            </div>
            <h2 className="text-base font-semibold text-zinc-100">
              Traceability Spine Matrix
            </h2>
            <p className="text-xs text-zinc-400 leading-relaxed">
              Verify continuous lineage across requirements, tasks, GitHub pull requests, JUnit test executions, and Tree-sitter semantic AST risk assessments.
            </p>
            <div className="flex items-center gap-1.5 pt-1 font-mono text-[10px] sm:text-[11px] text-zinc-300 flex-wrap">
              <span className="px-2 py-0.5 rounded bg-[#141418] border border-[#26262C]">REQ-SPEC</span>
              <ArrowRight className="h-3 w-3 text-zinc-500" />
              <span className="px-2 py-0.5 rounded bg-[#141418] border border-[#26262C]">ENG-TASK</span>
              <ArrowRight className="h-3 w-3 text-zinc-500" />
              <span className="px-2 py-0.5 rounded bg-[#141418] border border-[#26262C]">PR # / COMMIT</span>
              <ArrowRight className="h-3 w-3 text-zinc-500" />
              <span className="px-2 py-0.5 rounded bg-emerald-950/35 border border-emerald-500/35 text-emerald-300">
                JUNIT PASSED
              </span>
            </div>
          </div>

          <div className="shrink-0">
            <Link href="/traceability">
              <Button variant="secondary" size="sm" className="h-8 gap-1.5 text-xs">
                Open Traceability Matrix
                <ArrowRight className="h-3.5 w-3.5" />
              </Button>
            </Link>
          </div>
        </div>
      </div>

      {/* 2-Column: Recent AI Findings & Connected Repositories */}
      <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
        <Card className="p-4 border-[#1C1C21] bg-[#0E0E11] space-y-3">
          <div className="flex items-center justify-between gap-2 pb-2.5 border-b border-[#1C1C21]">
            <div>
              <CardTitle className="text-xs font-semibold text-zinc-100 flex items-center gap-2">
                <GitCommit className="h-3.5 w-3.5 text-zinc-400" />
                Recent AST Blast Radius Stream
              </CardTitle>
              <CardDescription className="text-[11px] text-zinc-400 mt-0.5">
                Automated semantic code risk assessments
              </CardDescription>
            </div>
            <Link href="/ai-insights">
              <Button variant="ghost" size="sm" className="h-7 text-xs">
                View All
              </Button>
            </Link>
          </div>

          <div className="space-y-2">
            {insightsStatus === "loading" && recentInsights.length === 0 ? (
              <CardListSkeleton count={3} />
            ) : insightsStatus === "error" && recentInsights.length === 0 ? (
              <ErrorBanner
                message={insightsError || "Unable to load PR blast radius feed."}
                onRetry={retryInsightsSection}
              />
            ) : recentInsights.length === 0 ? (
              <EmptyState
                compact
                icon={GitPullRequest}
                title="No analyses ingested yet"
                description="Inspect a pull request or push a commit in AI Insights to view semantic blast radius."
                secondaryAction={
                  <Link href="/ai-insights">
                    <Button variant="outline" size="sm" className="h-7 text-xs">
                      Open AI Insights
                    </Button>
                  </Link>
                }
              />
            ) : (
              recentInsights.map((item, idx) => (
                <Link
                  key={`${item.pr}-${idx}`}
                  href="/ai-insights"
                  className="flex items-center justify-between gap-3 p-2.5 rounded-md border border-[#1C1C21] bg-[#141418] hover:border-[#32323C] transition-colors"
                >
                  <div className="space-y-0.5 min-w-0 flex-1">
                    <div className="flex items-center gap-2 min-w-0">
                      <span className="font-mono text-xs font-semibold text-zinc-100 shrink-0">
                        {item.pr}
                      </span>
                      <span className="text-xs text-zinc-300 truncate">{item.title}</span>
                    </div>
                    <span className="text-[11px] text-zinc-400 font-mono">
                      Impacted files / symbols: {item.symbols}
                    </span>
                  </div>
                  <Badge
                    variant={
                      item.risk === "LOW"
                        ? "riskLow"
                        : item.risk === "MEDIUM"
                          ? "riskMedium"
                          : "riskHigh"
                    }
                    className="font-mono text-[10px] shrink-0"
                  >
                    {item.risk} ({item.score}%)
                  </Badge>
                </Link>
              ))
            )}
          </div>
        </Card>

        <Card className="p-4 border-[#1C1C21] bg-[#0E0E11] space-y-3">
          <div className="flex flex-wrap items-center justify-between gap-2 pb-2.5 border-b border-[#1C1C21]">
            <div>
              <CardTitle className="text-xs font-semibold text-zinc-100 flex items-center gap-2">
                <Activity className="h-3.5 w-3.5 text-zinc-400" />
                Connected Repositories &amp; Sync Health
              </CardTitle>
              <CardDescription className="text-[11px] text-zinc-400 mt-0.5">
                Workspace indexing, webhook sync status, and AI readiness
              </CardDescription>
            </div>
            <div className="flex items-center gap-2">
              <Badge
                variant={isProbing ? "outline" : allHealthy ? "success" : "warning"}
                className="font-mono tabular-nums text-[10px]"
              >
                {isProbing ? "CHECKING" : allHealthy ? "PLATFORM READY" : `${healthyCount}/${systemChecks.length} ACTIVE`}
              </Badge>
              <Link href="/repositories">
                <Button variant="ghost" size="sm" className="h-7 text-xs">
                  Manage
                </Button>
              </Link>
            </div>
          </div>

          <div className="space-y-1.5">
            {reposStatus === "loading" && connectedRepos.length === 0 ? (
              <CardListSkeleton count={3} />
            ) : reposStatus === "error" && connectedRepos.length === 0 ? (
              <ErrorBanner
                message={reposError || "Unable to load connected repositories."}
                onRetry={() => void retryRepositoriesSection()}
              />
            ) : connectedRepos.length === 0 ? (
              <EmptyState
                compact
                icon={FolderGit2}
                title="No repositories connected"
                description="Connect a GitHub repository to enable webhook delivery, commit scanning, and PR analysis."
                secondaryAction={
                  <Link href="/repositories">
                    <Button variant="outline" size="sm" className="h-7 text-xs">
                      Connect Repository
                    </Button>
                  </Link>
                }
              />
            ) : (
              connectedRepos.slice(0, 6).map((repo) => {
                const syncState = String(
                  repo.syncStatus || (repo.webhookInstalled !== false ? "SYNCED" : "PENDING")
                ).toUpperCase();
                const isSynced = syncState === "SYNCED";
                return (
                  <div
                    key={repo.id}
                    className="flex items-center justify-between gap-2 p-2.5 rounded-md border border-[#1C1C21] bg-[#141418] text-xs"
                  >
                    <div className="min-w-0 flex-1 space-y-0.5">
                      <div className="font-medium text-zinc-100 flex items-center gap-2 min-w-0">
                        <span className="truncate font-mono">{repo.fullName || repo.name}</span>
                        <span className="text-[10px] font-mono px-1.5 py-0.5 rounded bg-[#09090B] border border-[#26262C] text-zinc-300 shrink-0">
                          {repo.defaultBranch || "main"}
                        </span>
                      </div>
                      <Link
                        href={`/ai-insights?repoId=${repo.id}`}
                        className="inline-block text-[11px] text-zinc-400 hover:text-zinc-100 transition-colors"
                      >
                        Open AI Insights &rarr;
                      </Link>
                    </div>
                    <Badge
                      variant={isSynced ? "success" : "warning"}
                      className="shrink-0 font-mono text-[10px]"
                    >
                      {syncState}
                    </Badge>
                  </div>
                );
              })
            )}
          </div>
        </Card>
      </div>
    </div>
  );
}
