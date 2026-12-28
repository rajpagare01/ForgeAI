"use client";

import React, { Suspense, useEffect, useState, useCallback, useId, useRef } from "react";
import Link from "next/link";
import { useParams } from "next/navigation";
import { TraceabilitySpineFlow } from "@/components/traceability/TraceabilitySpineFlow";
import {
  Layers,
  ArrowLeft,
  ShieldCheck,
  ShieldAlert,
  Download,
  RefreshCw,
  GitBranch,
  Clock,
  Camera,
  CheckCircle2,
  PlusCircle,
} from "lucide-react";
import { Button } from "@/components/ui/button";
import { Badge } from "@/components/ui/badge";
import { ErrorBanner } from "@/components/ui/error-banner";
import { EmptyState } from "@/components/ui/empty-state";
import { RelativeTime } from "@/components/ui/relative-time";
import { TruncatedMonoId } from "@/components/ui/copy-button";
import { KpiGridSkeleton, CardListSkeleton } from "@/components/ui/skeleton";
import { useToast } from "@/components/ui/toast";
import {
  Dialog,
  DialogClose,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog";
import { Input } from "@/components/ui/input";
import { useTenant } from "@/lib/tenant-context";
import { apiClient, formatUserError } from "@/lib/api-client";
import {
  ProjectTraceabilityResponse,
  Repository,
  TraceabilitySnapshot,
} from "@/types";
import { resolveProjectRepoSyncPresentation } from "@/lib/repository-sync-helpers";

interface ProjectRepoEntry {
  id?: string;
  repositoryId?: string;
  repositoryName?: string;
  name?: string;
  syncStatus?: string;
  syncOutcome?: string;
  lastError?: string | null;
}

function TraceabilityMatrixContent() {
  const params = useParams();
  const projectId = (params?.projectId as string) || "";
  const { currentOrg, isLoading: isTenantLoading, activeWorkspace } = useTenant();
  const toast = useToast();
  const snapshotInputId = useId();

  const [traceData, setTraceData] = useState<ProjectTraceabilityResponse | null>(null);
  const [snapshots, setSnapshots] = useState<TraceabilitySnapshot[]>([]);
  const [repositories, setRepositories] = useState<ProjectRepoEntry[]>([]);
  const [authoritativeRepos, setAuthoritativeRepos] = useState<Record<string, Repository>>({});
  const [isLoading, setIsLoading] = useState<boolean>(true);
  const [isSyncing, setIsSyncing] = useState<boolean>(false);
  const [isSnapshotting, setIsSnapshotting] = useState<boolean>(false);
  const [snapshotLabel, setSnapshotLabel] = useState<string>("");
  const [showSnapshotDialog, setShowSnapshotDialog] = useState<boolean>(false);
  const [gapFilter, setGapFilter] = useState<string>("ALL");
  const [activeTab, setActiveTab] = useState<"spine" | "gaps" | "snapshots" | "repositories">("spine");
  const [errorMessage, setErrorMessage] = useState<string | null>(null);

  const loadSeqRef = useRef(0);

  const loadData = useCallback(async () => {
    if (isTenantLoading) return;
    if (!projectId || (!currentOrg?.id && !activeWorkspace?.id)) {
      setIsLoading(false);
      return;
    }
    const seq = ++loadSeqRef.current;
    setIsLoading(true);
    setErrorMessage(null);
    setAuthoritativeRepos({});

    const tracePromise = apiClient
      .getProjectTraceability<ProjectTraceabilityResponse>(projectId)
      .then((value) => {
        if (seq !== loadSeqRef.current) return;
        setTraceData(value);
        setIsLoading(false);
      })
      .catch((err: unknown) => {
        if (seq !== loadSeqRef.current) return;
        setTraceData(null);
        console.warn("Failed to load project traceability", {
          projectId,
          orgId: currentOrg?.id,
          workspaceId: activeWorkspace?.id,
          error: err,
        });
        setErrorMessage(
          formatUserError(
            err,
            "Failed to load traceability data. The project might not exist or the service is unreachable."
          )
        );
        setIsLoading(false);
      });

    const wsQuery = activeWorkspace?.id ? `?workspaceId=${activeWorkspace.id}` : "";
    const secondaryPromise = Promise.allSettled([
      apiClient.listTraceabilitySnapshots<TraceabilitySnapshot[]>(projectId),
      apiClient.listProjectRepositories<ProjectRepoEntry[]>(projectId),
      apiClient.get<Repository[]>(`/api/v1/repositories${wsQuery}`),
    ]).then(([snapResp, repoResp, wsReposResp]) => {
      if (seq !== loadSeqRef.current) return;
      if (snapResp.status === "fulfilled" && Array.isArray(snapResp.value)) {
        setSnapshots(snapResp.value);
      } else {
        setSnapshots([]);
      }
      if (repoResp.status === "fulfilled" && Array.isArray(repoResp.value)) {
        setRepositories(repoResp.value);
      } else {
        setRepositories([]);
      }
      if (wsReposResp.status === "fulfilled" && Array.isArray(wsReposResp.value)) {
        const byId: Record<string, Repository> = {};
        for (const r of wsReposResp.value) {
          if (r?.id) byId[r.id] = r;
        }
        setAuthoritativeRepos(byId);
      }
    });

    await Promise.allSettled([tracePromise, secondaryPromise]);
  }, [projectId, currentOrg?.id, activeWorkspace?.id, isTenantLoading]);

  useEffect(() => {
    if (projectId && !isTenantLoading && (currentOrg?.id || activeWorkspace?.id)) {
      void loadData();
    }
  }, [loadData, projectId, isTenantLoading, currentOrg?.id, activeWorkspace?.id]);

  const handleSync = async () => {
    setIsSyncing(true);
    setErrorMessage(null);
    try {
      await apiClient.syncTraceability(projectId);
      toast.success("Traceability links synchronized.");
      await loadData();
    } catch (err: unknown) {
      const msg = formatUserError(err, "Failed to synchronize traceability links.");
      setErrorMessage(msg);
      toast.error(msg);
    } finally {
      setIsSyncing(false);
    }
  };

  const handleCreateSnapshot = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!snapshotLabel.trim()) return;
    setIsSnapshotting(true);
    setErrorMessage(null);
    try {
      await apiClient.createTraceabilitySnapshot(projectId, { snapshotName: snapshotLabel.trim() });
      toast.success(`Saved snapshot "${snapshotLabel.trim()}".`);
      setSnapshotLabel("");
      setShowSnapshotDialog(false);
      await loadData();
    } catch (err: unknown) {
      const msg = formatUserError(err, "Failed to create governance snapshot.");
      setErrorMessage(msg);
      toast.error(msg);
    } finally {
      setIsSnapshotting(false);
    }
  };

  const handleExportAudit = () => {
    if (!traceData) return;
    const blob = new Blob([JSON.stringify(traceData, null, 2)], { type: "application/json" });
    const url = URL.createObjectURL(blob);
    const a = document.createElement("a");
    a.href = url;
    a.download = `forgeai-traceability-audit-${projectId}-${new Date().toISOString().split("T")[0]}.json`;
    document.body.appendChild(a);
    a.click();
    a.remove();
    URL.revokeObjectURL(url);
    toast.success("Audit JSON downloaded.");
  };

  const health = traceData?.health;
  const gaps = Array.isArray(traceData?.gaps) ? traceData.gaps : [];
  const filteredGaps = gaps.filter((g) => gapFilter === "ALL" || g.severity === gapFilter);
  const linkedRepos = (traceData?.repositories || repositories) as ProjectRepoEntry[];

  return (
    <div className="space-y-5">
      {/* Breadcrumb & Header */}
      <div className="relative rounded-lg border border-[#1C1C21] bg-[#0E0E11] p-4 sm:p-5 hairline-highlight">
        <div className="flex flex-col lg:flex-row lg:items-center justify-between gap-4">
          <div className="space-y-1.5 min-w-0">
            <div className="flex flex-wrap items-center gap-1.5 text-xs text-zinc-400 font-mono">
              <Link href="/projects" className="hover:text-zinc-100 transition-colors flex items-center gap-1">
                <ArrowLeft className="h-3 w-3" /> Projects
              </Link>
              <span>/</span>
              <TruncatedMonoId value={projectId} length={10} fallback="PROJECT" />
              <span>/</span>
              <span className="text-zinc-100 font-semibold font-sans">Traceability Matrix</span>
            </div>
            <div className="flex items-center gap-2 pt-0.5">
              <div className="p-1.5 rounded-md bg-[#141418] text-zinc-200 border border-[#26262C]">
                <Layers className="h-4 w-4" />
              </div>
              <h1 className="text-lg sm:text-xl font-semibold tracking-tight text-zinc-100">
                Engineering Traceability &amp; Lineage
              </h1>
            </div>
            <p className="text-xs text-zinc-400 max-w-2xl">
              Live authoritative spine: Requirement → Task → Code Artifact → Commit → Pull Request → Test Run → AI Risk → Merge Readiness.
            </p>
          </div>

          <div className="flex flex-wrap items-center gap-2 shrink-0">
            <Button
              variant="outline"
              size="sm"
              onClick={() => void handleSync()}
              disabled={isSyncing || isLoading || isTenantLoading}
              className="h-8 gap-1.5 text-xs"
            >
              <RefreshCw className={`h-3.5 w-3.5 ${isSyncing ? "animate-spin" : ""}`} />
              {isSyncing ? "Syncing..." : "Sync Lineage"}
            </Button>

            <Button
              variant="outline"
              size="sm"
              onClick={() => setShowSnapshotDialog(true)}
              disabled={isLoading || isTenantLoading}
              className="h-8 gap-1.5 text-xs"
            >
              <Camera className="h-3.5 w-3.5" />
              Snapshot State
            </Button>

            <Button
              size="sm"
              onClick={handleExportAudit}
              disabled={!traceData || isLoading || isTenantLoading}
              className="h-8 gap-1.5 text-xs"
            >
              <Download className="h-3.5 w-3.5" />
              Export Audit
            </Button>
          </div>
        </div>
      </div>

      {errorMessage && !isTenantLoading && (
        <ErrorBanner
          message={errorMessage}
          onRetry={() => void loadData()}
          retrying={isLoading}
          onDismiss={() => setErrorMessage(null)}
        />
      )}

      {/* Accessible Snapshot Creation Dialog */}
      <Dialog
        open={showSnapshotDialog}
        onOpenChange={(next) => !isSnapshotting && setShowSnapshotDialog(next)}
        maxWidthClass="max-w-md"
      >
        <DialogHeader>
          <div>
            <DialogTitle>Save Governance Snapshot</DialogTitle>
            <DialogDescription>
              Create an immutable governance snapshot of the full delivery spine, gaps, and health scores for compliance audits.
            </DialogDescription>
          </div>
          <DialogClose onClose={() => !isSnapshotting && setShowSnapshotDialog(false)} />
        </DialogHeader>
        <form onSubmit={(e) => void handleCreateSnapshot(e)} className="mt-3 space-y-3">
          <div className="space-y-1">
            <label htmlFor={snapshotInputId} className="block text-xs font-medium text-zinc-200">
              Snapshot Label
            </label>
            <Input
              id={snapshotInputId}
              type="text"
              placeholder="e.g. Release v1.0 Production Audit"
              value={snapshotLabel}
              onChange={(e) => setSnapshotLabel(e.target.value)}
              autoFocus
              required
            />
          </div>
          <DialogFooter>
            <Button
              type="button"
              variant="outline"
              size="sm"
              disabled={isSnapshotting}
              onClick={() => setShowSnapshotDialog(false)}
            >
              Cancel
            </Button>
            <Button type="submit" size="sm" disabled={isSnapshotting || !snapshotLabel.trim()}>
              {isSnapshotting ? "Saving..." : "Save Snapshot"}
            </Button>
          </DialogFooter>
        </form>
      </Dialog>

      {/* Health & Governance KPI Card Strip */}
      {(isLoading || isTenantLoading) && !health ? (
        <KpiGridSkeleton count={4} />
      ) : (
        health && (
          <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-3">
            <div className="rounded-lg border border-[#1C1C21] bg-[#0E0E11] p-3.5 space-y-2">
              <div className="flex items-center justify-between">
                <span className="text-xs font-medium text-zinc-300">Project Lineage</span>
                <Badge
                  variant={
                    health.status === "GREEN"
                      ? "success"
                      : health.status === "AMBER"
                        ? "warning"
                        : "destructive"
                  }
                  className="font-mono text-[10px] uppercase font-semibold"
                >
                  {health.status}
                </Badge>
              </div>
              <div className="text-2xl font-semibold font-mono tabular-nums text-zinc-100">
                {health.healthScore ?? 0} <span className="text-xs text-zinc-400 font-normal">/ 100</span>
              </div>
              <div className="w-full bg-[#1C1C21] rounded-full h-1.5 overflow-hidden">
                <div
                  className={`h-full rounded-full ${
                    health.status === "GREEN"
                      ? "bg-emerald-500"
                      : health.status === "AMBER"
                        ? "bg-amber-500"
                        : "bg-rose-500"
                  }`}
                  style={{ width: `${Math.min(100, Math.max(0, health.healthScore ?? 0))}%` }}
                />
              </div>
            </div>

            <div className="rounded-lg border border-[#1C1C21] bg-[#0E0E11] p-3.5 space-y-1">
              <div className="text-xs font-medium text-zinc-300">Requirements Complete</div>
              <div className="text-2xl font-semibold text-emerald-300 font-mono tabular-nums">
                {health.requirementsCompleted ?? 0}{" "}
                <span className="text-xs text-zinc-400 font-normal">/ {health.totalRequirements ?? 0}</span>
              </div>
              <div className="text-[11px] text-zinc-400 font-mono">
                {(health.requirementsAtRisk ?? 0) > 0 ? (
                  <span className="text-amber-300">{health.requirementsAtRisk} at risk</span>
                ) : (
                  "Continuous verification active"
                )}
              </div>
            </div>

            <div className="rounded-lg border border-[#1C1C21] bg-[#0E0E11] p-3.5 space-y-1">
              <div className="text-xs font-medium text-zinc-300">Tasks &amp; Code Lineage</div>
              <div className="text-2xl font-semibold text-zinc-100 font-mono tabular-nums">
                {health.openTasks ?? 0} <span className="text-xs text-zinc-400 font-normal">active tasks</span>
              </div>
              <div className="text-[11px] text-zinc-400 font-mono">
                {health.activePrs ?? 0} pull requests linked across repositories
              </div>
            </div>

            <div className="rounded-lg border border-[#1C1C21] bg-[#0E0E11] p-3.5 space-y-1">
              <div className="text-xs font-medium text-zinc-300">Delivery Gaps Detected</div>
              <div className="text-2xl font-semibold font-mono tabular-nums text-amber-300">
                {gaps.length}
              </div>
              <div className="text-[11px] text-zinc-400 font-mono">
                {(health.blockedTasks ?? 0) > 0 ? (
                  <span className="text-rose-300 font-semibold">{health.blockedTasks} blocker(s) present</span>
                ) : (
                  "Automated gap mitigation engine active"
                )}
              </div>
            </div>
          </div>
        )
      )}

      {/* Health Reasons Alerts */}
      {health?.reasons && health.reasons.length > 0 && (
        <div className="rounded-lg border border-[#1C1C21] bg-[#141418] p-3.5 space-y-2">
          <div className="text-xs font-semibold uppercase text-zinc-300 flex items-center gap-1.5 tracking-wider">
            <ShieldCheck className="h-4 w-4 text-zinc-200" />
            Deterministic Governance Audit Notes
          </div>
          <div className="grid grid-cols-1 md:grid-cols-2 gap-2">
            {health.reasons.map((r, i) => (
              <div key={i} className="flex items-center gap-2 text-xs text-zinc-200">
                <div className="h-1.5 w-1.5 rounded-full bg-zinc-400 shrink-0" />
                <span>{r}</span>
              </div>
            ))}
          </div>
        </div>
      )}

      {/* Navigation Sub-Tabs */}
      <div className="flex overflow-x-auto border-b border-[#1C1C21] gap-5 text-xs font-medium text-zinc-400" role="tablist">
        {(
          [
            { id: "spine", label: `Delivery Spine Flow (${traceData?.chains?.length || 0})` },
            { id: "gaps", label: "Gap Inspector", badge: gaps.length },
            { id: "snapshots", label: `Historical Snapshots (${snapshots.length})` },
            { id: "repositories", label: `Connected Repositories (${linkedRepos.length})` },
          ] as const
        ).map((tab) => (
          <button
            key={tab.id}
            type="button"
            role="tab"
            aria-selected={activeTab === tab.id}
            onClick={() => setActiveTab(tab.id)}
            className={`pb-2.5 whitespace-nowrap transition-colors flex items-center gap-1.5 cursor-pointer ${
              activeTab === tab.id
                ? "text-zinc-100 border-b-2 border-zinc-100 font-semibold"
                : "hover:text-zinc-200"
            }`}
          >
            {tab.label}
            {"badge" in tab && tab.badge > 0 && (
              <Badge variant="warning" className="text-[10px] px-1.5 py-0 font-mono">
                {tab.badge}
              </Badge>
            )}
          </button>
        ))}
      </div>

      {activeTab === "spine" && (
        <TraceabilitySpineFlow
          chains={traceData?.chains || []}
          isLoading={isLoading || isTenantLoading}
          onSync={() => void handleSync()}
        />
      )}

      {activeTab === "gaps" &&
        (isLoading || isTenantLoading ? (
          <CardListSkeleton count={4} />
        ) : (
          <div className="space-y-4">
            <div className="flex flex-wrap items-center justify-between gap-3 rounded-lg border border-[#1C1C21] bg-[#0E0E11] p-3.5">
              <div className="text-xs text-zinc-300">
                Showing {filteredGaps.length} of {gaps.length} detected governance gaps across the delivery spine.
              </div>
              <div className="flex flex-wrap items-center gap-1.5">
                <span className="text-xs text-zinc-400">Filter Severity:</span>
                {(["ALL", "HIGH", "MEDIUM", "LOW"] as const).map((sev) => (
                  <button
                    key={sev}
                    type="button"
                    onClick={() => setGapFilter(sev)}
                    className={`rounded px-2 py-0.5 text-xs font-medium font-mono transition-colors cursor-pointer ${
                      gapFilter === sev
                        ? "bg-zinc-100 text-zinc-900 font-semibold"
                        : "bg-[#141418] text-zinc-300 hover:text-white border border-[#26262C]"
                    }`}
                  >
                    {sev}
                  </button>
                ))}
              </div>
            </div>

            {filteredGaps.length === 0 ? (
              <EmptyState
                icon={CheckCircle2}
                title="Zero Governance Gaps Detected"
                description="All requirements, tasks, PRs, and verification suites satisfy integrity invariants."
              />
            ) : (
              <div className="grid grid-cols-1 md:grid-cols-2 gap-3">
                {filteredGaps.map((gap, idx) => (
                  <div key={idx} className="rounded-lg border border-[#1C1C21] bg-[#0E0E11] p-3.5 space-y-2.5">
                    <div className="flex items-center justify-between gap-2">
                      <span className="font-mono text-xs font-semibold text-zinc-100">{gap.gapType}</span>
                      <Badge
                        variant={
                          gap.severity === "HIGH" || gap.severity === "CRITICAL"
                            ? "destructive"
                            : gap.severity === "MEDIUM"
                              ? "warning"
                              : "secondary"
                        }
                        className="text-[10px] font-mono"
                      >
                        {gap.severity}
                      </Badge>
                    </div>
                    <div>
                      <div className="text-xs font-semibold text-zinc-100">{gap.artifactName}</div>
                      <div className="text-xs text-zinc-400 mt-1">{gap.evidence}</div>
                    </div>
                    <div className="p-2.5 rounded bg-[#141418] border border-[#1C1C21] text-[11px] text-amber-200 flex items-start gap-2">
                      <ShieldAlert className="h-3.5 w-3.5 text-amber-400 shrink-0 mt-0.5" />
                      <span>{gap.recommendation}</span>
                    </div>
                  </div>
                ))}
              </div>
            )}
          </div>
        ))}

      {activeTab === "snapshots" &&
        (isLoading || isTenantLoading ? (
          <CardListSkeleton count={3} />
        ) : (
          <div className="space-y-3.5">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <h3 className="text-sm font-semibold text-zinc-100">Immutable Governance Snapshots</h3>
              <Button variant="outline" size="sm" onClick={() => setShowSnapshotDialog(true)} className="gap-1.5 text-xs h-8">
                <Camera className="h-3.5 w-3.5" />
                New Snapshot
              </Button>
            </div>

            {snapshots.length === 0 ? (
              <EmptyState
                icon={Clock}
                title="No Snapshots Created Yet"
                description="Save snapshots at major milestones or PR merges for immutable compliance records."
                actionLabel="Create First Snapshot"
                onAction={() => setShowSnapshotDialog(true)}
              />
            ) : (
              <div className="space-y-2">
                {snapshots.map((snap) => (
                  <div
                    key={snap.id}
                    className="flex flex-col sm:flex-row sm:items-center justify-between gap-3 p-3.5 rounded-lg border border-[#1C1C21] bg-[#0E0E11]"
                  >
                    <div className="space-y-1 min-w-0">
                      <div className="flex flex-wrap items-center gap-2">
                        <span className="text-sm font-medium text-zinc-100">{snap.snapshotName}</span>
                        {snap.prNumber && (
                          <Badge variant="outline" className="font-mono text-[10px]">
                            PR #{snap.prNumber}
                          </Badge>
                        )}
                        {snap.commitSha && (
                          <TruncatedMonoId value={snap.commitSha} length={7} />
                        )}
                      </div>
                      <p className="text-[11px] text-zinc-400 font-mono flex items-center gap-1.5">
                        <span>Captured</span>
                        <RelativeTime value={snap.createdAt} />
                      </p>
                    </div>
                    <Button
                      variant="outline"
                      size="sm"
                      onClick={() => {
                        try {
                          const parsed = JSON.parse(snap.snapshotData) as ProjectTraceabilityResponse;
                          setTraceData(parsed);
                          setActiveTab("spine");
                          toast.info(`Viewing snapshot "${snap.snapshotName}".`);
                        } catch {
                          const msg = "Failed to parse snapshot payload.";
                          setErrorMessage(msg);
                          toast.error(msg);
                        }
                      }}
                      className="text-xs h-7 shrink-0"
                    >
                      View Snapshot
                    </Button>
                  </div>
                ))}
              </div>
            )}
          </div>
        ))}

      {activeTab === "repositories" &&
        (isLoading || isTenantLoading ? (
          <CardListSkeleton count={3} />
        ) : (
          <div className="space-y-3.5">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <h3 className="text-sm font-semibold text-zinc-100">Project Connected Repositories</h3>
              <Link href="/repositories">
                <Button variant="outline" size="sm" className="gap-1.5 text-xs h-8">
                  <PlusCircle className="h-3.5 w-3.5" />
                  Manage Source Control
                </Button>
              </Link>
            </div>

            {linkedRepos.length === 0 ? (
              <EmptyState
                icon={GitBranch}
                title="No Repositories Linked"
                description="Link a connected GitHub repository to this project to track commits, PRs, and AST blast radius."
                secondaryAction={
                  <Link href="/repositories">
                    <Button size="sm" className="h-8 text-xs">
                      Go to Repositories
                    </Button>
                  </Link>
                }
              />
            ) : (
              <div className="grid grid-cols-1 md:grid-cols-2 gap-3">
                {linkedRepos.map((repo) => {
                  const syncInfo = resolveProjectRepoSyncPresentation(repo, authoritativeRepos);
                  const badgeClass =
                    syncInfo.tone === "emerald"
                      ? "text-emerald-300 border-emerald-800 bg-emerald-950/30"
                      : syncInfo.tone === "rose"
                        ? "text-rose-300 border-rose-800 bg-rose-950/30"
                        : syncInfo.tone === "amber"
                          ? "text-amber-200 border-amber-800 bg-amber-950/30"
                          : syncInfo.tone === "sky"
                            ? "text-sky-300 border-sky-800 bg-sky-950/30"
                            : "text-zinc-300 border-zinc-700 bg-zinc-900/40";
                  return (
                    <div
                      key={repo.id || repo.repositoryId}
                      className="p-3.5 rounded-lg border border-[#1C1C21] bg-[#0E0E11] space-y-2"
                    >
                      <div className="flex items-center justify-between gap-2">
                        <div className="flex items-center gap-2 min-w-0">
                          <GitBranch className="h-4 w-4 text-zinc-400 shrink-0" />
                          <span className="font-mono font-medium text-sm text-zinc-100 truncate">
                            {repo.repositoryName || repo.name || "Connected Repository"}
                          </span>
                        </div>
                        <Badge
                          variant="outline"
                          className={`font-mono text-[10px] shrink-0 ${badgeClass}`}
                          title={syncInfo.lastError || undefined}
                        >
                          {syncInfo.label}
                        </Badge>
                      </div>
                      <div className="text-[11px] text-zinc-400 font-mono flex items-center gap-1.5">
                        <span>Repository ID:</span>
                        <TruncatedMonoId value={repo.repositoryId || repo.id} length={12} />
                      </div>
                      {syncInfo.lastError && (syncInfo.tone === "rose" || syncInfo.tone === "amber") && (
                        <div
                          className={`text-[11px] font-mono truncate ${
                            syncInfo.tone === "rose" ? "text-rose-300" : "text-amber-200"
                          }`}
                          title={syncInfo.lastError}
                        >
                          {syncInfo.lastError}
                        </div>
                      )}
                    </div>
                  );
                })}
              </div>
            )}
          </div>
        ))}
    </div>
  );
}

export default function TraceabilityMatrixPage() {
  return (
    <Suspense fallback={<CardListSkeleton count={4} />}>
      <TraceabilityMatrixContent />
    </Suspense>
  );
}
