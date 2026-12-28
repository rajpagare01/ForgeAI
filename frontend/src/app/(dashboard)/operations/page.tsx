"use client";

import React, { useState, useEffect, useCallback, useRef } from "react";
import { useTenant } from "@/lib/tenant-context";
import { useAuth } from "@/lib/auth-context";
import { apiClient, formatUserError } from "@/lib/api-client";
import {
  ShieldCheck,
  RefreshCw,
  CheckCircle2,
  GitPullRequest,
  Cpu,
  RotateCcw,
  Clock,
  Layers,
  Zap,
  Lock,
  ChevronDown,
  ChevronRight,
  Server,
} from "lucide-react";
import { Card, CardTitle, CardDescription } from "@/components/ui/card";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { ErrorBanner } from "@/components/ui/error-banner";
import { EmptyState } from "@/components/ui/empty-state";
import { KpiGridSkeleton, TableSkeleton } from "@/components/ui/skeleton";
import { RelativeTime } from "@/components/ui/relative-time";
import { TruncatedMonoId } from "@/components/ui/copy-button";
import { useToast } from "@/components/ui/toast";
import { AuditExplorerPanel } from "@/components/operations/AuditExplorerPanel";

interface OutboxStats {
  pending: number;
  retrying: number;
  deadLetter: number;
  totalUnpublished: number;
  rateLimitRemaining: number;
}

interface DeadLetterEvent {
  id: string;
  aggregateType: string;
  aggregateId: string;
  eventType: string;
  attemptCount: number;
  maxAttempts: number;
  status: string;
  lastError?: string;
  deadLetterAt?: string;
  createdAt: string;
}

interface GitHubStats {
  activeInstallations: number;
  quarantinedInstallations: number;
  suspendedInstallations: number;
  rateLimitRemaining?: number | null;
  rateLimitReset?: number | null;
}

interface CircuitBreakerItem {
  serviceName: string;
  state: "CLOSED" | "HALF_OPEN" | "OPEN";
  isOpen: boolean;
  consecutiveFailures: number;
  openedAt?: string;
  resetTimeoutSeconds: number;
}

interface TraceabilityStats {
  syncTotal: number;
  syncFailures: number;
  degradedTotal: number;
  projectsProcessed: number;
  gapsDetected: number;
}

interface AIStats {
  ai_analysis_total: number;
  ai_analysis_success_total: number;
  ai_analysis_failure_total: number;
  ai_provider_failures: number;
  ai_fallback_total: number;
  latency_p50_ms: number;
  latency_p95_ms: number;
  latency_p99_ms: number;
}

interface AuditEventItem {
  id: string;
  organizationId: string;
  actorUserId?: string;
  eventType: string;
  entityType: string;
  entityId?: string | null;
  action: string;
  outcome: string;
  correlationId?: string;
  traceId?: string;
  createdAt?: string | null;
  metadata?: Record<string, unknown>;
}

export default function OperationsDashboardPage() {
  const { currentOrg, activeWorkspace, isLoading: isTenantLoading } = useTenant();
  useAuth();
  const toast = useToast();

  const [loading, setLoading] = useState(true);
  const [refreshing, setRefreshing] = useState(false);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);

  const [outboxStats, setOutboxStats] = useState<OutboxStats | null>(null);
  const [deadLetters, setDeadLetters] = useState<DeadLetterEvent[]>([]);
  const [githubStats, setGithubStats] = useState<GitHubStats | null>(null);
  const [circuitBreakers, setCircuitBreakers] = useState<CircuitBreakerItem[]>([]);
  const [traceabilityStats, setTraceabilityStats] = useState<TraceabilityStats | null>(null);
  const [aiStats, setAiStats] = useState<AIStats | null>(null);
  const [auditEvents, setAuditEvents] = useState<AuditEventItem[]>([]);
  const [replayingId, setReplayingId] = useState<string | null>(null);
  const [showPlatformInternals, setShowPlatformInternals] = useState<boolean>(false);

  const fetchSeqRef = useRef(0);
  const activeTenantKey = currentOrg?.id || activeWorkspace?.id || null;

  // Reset tenant-scoped telemetry immediately on workspace switch
  useEffect(() => {
    fetchSeqRef.current += 1;
    setOutboxStats(null);
    setDeadLetters([]);
    setGithubStats(null);
    setCircuitBreakers([]);
    setTraceabilityStats(null);
    setAiStats(null);
    setAuditEvents([]);
    setErrorMsg(null);
    setLoading(true);
  }, [activeTenantKey]);

  const fetchData = useCallback(async () => {
    if (isTenantLoading) return;
    if (!activeTenantKey) {
      setLoading(false);
      setRefreshing(false);
      return;
    }
    const seq = ++fetchSeqRef.current;
    try {
      setErrorMsg(null);
      const [
        outboxRes,
        deadLetterRes,
        githubRes,
        circuitRes,
        traceRes,
        aiMetricsRes,
        auditRes,
      ] = await Promise.allSettled([
        apiClient.get<OutboxStats>("/api/v1/operations/outbox/stats"),
        apiClient.get<DeadLetterEvent[]>("/api/v1/operations/outbox/dead-letter"),
        apiClient.get<GitHubStats>("/api/v1/operations/github/stats"),
        apiClient.get<CircuitBreakerItem[]>("/api/v1/operations/circuit-breakers"),
        apiClient.get<TraceabilityStats>("/api/v1/operations/traceability/stats"),
        apiClient.get<AIStats>("/api/v1/ai/metrics"),
        apiClient.get<AuditEventItem[]>("/api/v1/operations/audit-events"),
      ]);

      if (seq !== fetchSeqRef.current) return;

      const settledList = [outboxRes, deadLetterRes, githubRes, circuitRes, traceRes, aiMetricsRes, auditRes];
      const rejectedCount = settledList.filter((r) => r.status === "rejected").length;
      if (rejectedCount > 0) {
        const firstRejected = settledList.find((r): r is PromiseRejectedResult => r.status === "rejected");
        const reasonMsg = formatUserError(
          firstRejected?.reason,
          "Some telemetry endpoints failed to respond."
        );
        setErrorMsg(`Partial telemetry outage (${rejectedCount}/${settledList.length} feeds degraded): ${reasonMsg}`);
      }

      if (outboxRes.status === "fulfilled" && outboxRes.value) setOutboxStats(outboxRes.value);
      if (deadLetterRes.status === "fulfilled" && Array.isArray(deadLetterRes.value)) {
        setDeadLetters(deadLetterRes.value);
      }
      if (githubRes.status === "fulfilled" && githubRes.value) setGithubStats(githubRes.value);
      if (circuitRes.status === "fulfilled" && Array.isArray(circuitRes.value)) {
        setCircuitBreakers(circuitRes.value);
      }
      if (traceRes.status === "fulfilled" && traceRes.value) setTraceabilityStats(traceRes.value);
      if (aiMetricsRes.status === "fulfilled" && aiMetricsRes.value) setAiStats(aiMetricsRes.value);
      if (auditRes.status === "fulfilled" && Array.isArray(auditRes.value)) setAuditEvents(auditRes.value);
    } catch (err) {
      if (seq === fetchSeqRef.current) {
        console.error("Operations data fetching error:", err);
        setErrorMsg(formatUserError(err, "Failed to load operational telemetry."));
      }
    } finally {
      if (seq === fetchSeqRef.current) {
        setLoading(false);
        setRefreshing(false);
      }
    }
  }, [activeTenantKey, isTenantLoading]);

  useEffect(() => {
    void fetchData();
  }, [fetchData]);

  const handleReplay = async (eventId: string) => {
    if (!activeTenantKey) return;
    setReplayingId(eventId);
    try {
      await apiClient.post(`/api/v1/operations/outbox/events/${eventId}/replay`, {});
      toast.success(`Scheduled replay for outbox event ${eventId.slice(0, 8)}.`);
      await fetchData();
    } catch (err) {
      const msg = formatUserError(err, "Unable to replay the outbox event right now.");
      setErrorMsg(msg);
      toast.error(msg);
    } finally {
      setReplayingId(null);
    }
  };

  const successRateDisplay =
    aiStats && aiStats.ai_analysis_total > 0
      ? `${Math.round((aiStats.ai_analysis_success_total / aiStats.ai_analysis_total) * 100)}%`
      : "—";

  return (
    <div className="space-y-5">
      {/* Top Header */}
      <div className="relative rounded-lg border border-[#1C1C21] bg-[#0E0E11] p-4 sm:p-5 hairline-highlight">
        <div className="flex flex-col lg:flex-row lg:items-center justify-between gap-4">
          <div className="space-y-1">
            <div className="flex flex-wrap items-center gap-2">
              <ShieldCheck className="h-5 w-5 text-emerald-400" />
              <h1 className="text-lg sm:text-xl font-semibold tracking-tight text-zinc-100">
                Operations &amp; Governance
              </h1>
              <Badge variant="success" className="font-mono text-[10px]">
                AUDIT &amp; WEBHOOKS
              </Badge>
            </div>
            <p className="text-xs text-zinc-400">
              Immutable tenant governance audit trail, GitHub App webhook health, and traceability verification.
            </p>
          </div>
          <div className="flex flex-wrap items-center gap-2">
            <Badge variant="outline" className="font-mono text-[11px]">
              {currentOrg?.name || activeWorkspace?.name || "Personal Workspace"}
            </Badge>
            <Button
              size="sm"
              variant="outline"
              onClick={() => setShowPlatformInternals((prev) => !prev)}
              className="h-8 text-xs gap-1.5"
            >
              <Server className="h-3.5 w-3.5 text-zinc-400" />
              {showPlatformInternals ? "Hide Internals" : "Platform Internals"}
              {showPlatformInternals ? (
                <ChevronDown className="h-3.5 w-3.5 text-zinc-400" />
              ) : (
                <ChevronRight className="h-3.5 w-3.5 text-zinc-400" />
              )}
            </Button>
            <Button
              size="sm"
              variant="secondary"
              onClick={() => {
                setRefreshing(true);
                void fetchData();
              }}
              disabled={refreshing || loading}
              className="h-8 text-xs gap-1.5"
            >
              <RefreshCw className={`h-3.5 w-3.5 ${refreshing || loading ? "animate-spin" : ""}`} />
              Refresh
            </Button>
          </div>
        </div>
      </div>

      {errorMsg && (
        <ErrorBanner
          variant="warning"
          message={errorMsg}
          onRetry={() => {
            setRefreshing(true);
            void fetchData();
          }}
          retrying={refreshing}
          onDismiss={() => setErrorMsg(null)}
        />
      )}

      {/* Primary KPIs */}
      {loading && !githubStats && !traceabilityStats && !aiStats ? (
        <KpiGridSkeleton count={3} className="lg:grid-cols-3" />
      ) : (
        <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-3">
          <Card className="p-4 border-[#1C1C21] bg-[#0E0E11] space-y-2.5">
            <div className="flex items-center justify-between text-xs text-zinc-300">
              <span className="font-medium">GitHub Integration &amp; Webhook Health</span>
              <GitPullRequest className="h-3.5 w-3.5 text-zinc-400" />
            </div>
            <div className="text-2xl font-semibold text-zinc-100 font-mono tabular-nums">
              {githubStats?.activeInstallations ?? 0}
              <span className="text-xs font-normal font-sans text-zinc-400 ml-1.5">active apps</span>
            </div>
            <div className="text-[11px] text-zinc-300 space-y-1 pt-2 border-t border-[#1C1C21] font-mono">
              <div className="flex justify-between">
                <span className="text-zinc-400">Rate Limit Left:</span>
                <span>{githubStats?.rateLimitRemaining != null ? githubStats.rateLimitRemaining : "—"}</span>
              </div>
              <div className="flex justify-between">
                <span className="text-zinc-400">Quarantined:</span>
                <span className="text-amber-300">{githubStats?.quarantinedInstallations ?? 0}</span>
              </div>
              <div className="flex justify-between">
                <span className="text-zinc-400">Suspended:</span>
                <span className="text-rose-300">{githubStats?.suspendedInstallations ?? 0}</span>
              </div>
            </div>
          </Card>

          <Card className="p-4 border-[#1C1C21] bg-[#0E0E11] space-y-2.5">
            <div className="flex items-center justify-between text-xs text-zinc-300">
              <span className="font-medium">Traceability Health</span>
              <ShieldCheck className="h-3.5 w-3.5 text-emerald-400" />
            </div>
            <div className="text-2xl font-semibold text-zinc-100 font-mono tabular-nums">
              {traceabilityStats?.syncTotal ?? 0}
              <span className="text-xs font-normal font-sans text-zinc-400 ml-1.5">sync cycles</span>
            </div>
            <div className="text-[11px] text-zinc-300 space-y-1 pt-2 border-t border-[#1C1C21] font-mono">
              <div className="flex justify-between">
                <span className="text-zinc-400">Projects Evaluated:</span>
                <span>{traceabilityStats?.projectsProcessed ?? 0}</span>
              </div>
              <div className="flex justify-between">
                <span className="text-zinc-400">Sync Failures:</span>
                <span className={traceabilityStats && traceabilityStats.syncFailures > 0 ? "text-rose-300" : "text-emerald-300"}>
                  {traceabilityStats?.syncFailures ?? 0}
                </span>
              </div>
              <div className="flex justify-between">
                <span className="text-zinc-400">Gaps Detected:</span>
                <span className="text-amber-300">{traceabilityStats?.gapsDetected ?? 0}</span>
              </div>
            </div>
          </Card>

          <Card className="p-4 border-[#1C1C21] bg-[#0E0E11] space-y-2.5">
            <div className="flex items-center justify-between text-xs text-zinc-300">
              <span className="font-medium">AI Analysis Telemetry</span>
              <Cpu className="h-3.5 w-3.5 text-zinc-400" />
            </div>
            <div className="text-2xl font-semibold text-zinc-100 font-mono tabular-nums">
              {aiStats?.ai_analysis_total ?? 0}
              <span className="text-xs font-normal font-sans text-zinc-400 ml-1.5">analyses</span>
            </div>
            <div className="text-[11px] text-zinc-300 space-y-1 pt-2 border-t border-[#1C1C21] font-mono">
              <div className="flex justify-between">
                <span className="text-zinc-400">Success Rate:</span>
                <span className="text-emerald-300">{successRateDisplay}</span>
              </div>
              <div className="flex justify-between">
                <span className="text-zinc-400">Fallback Invocations:</span>
                <span className="text-amber-300">{aiStats?.ai_fallback_total ?? 0}</span>
              </div>
              <div className="flex justify-between">
                <span className="text-zinc-400">p95 Latency:</span>
                <span>{aiStats?.latency_p95_ms ?? 0} ms</span>
              </div>
            </div>
          </Card>
        </div>
      )}

      {/* Primary View: Immutable Audit Trail */}
      <Card className="p-4 border-[#1C1C21] bg-[#0E0E11] space-y-3">
        <div className="flex flex-wrap items-center justify-between gap-2 pb-2 border-b border-[#1C1C21]">
          <div>
            <CardTitle className="text-xs font-semibold text-zinc-100 flex items-center gap-2">
              <Lock className="h-3.5 w-3.5 text-zinc-400" />
              Immutable Governance Audit Log
            </CardTitle>
            <CardDescription className="text-[11px] text-zinc-400 mt-0.5">
              Append-only audit trail partitioned by organization with trigger-enforced immutability.
            </CardDescription>
          </div>
          <Badge variant="success" className="font-mono text-[10px]">
            IMMUTABLE TRIGGER ACTIVE
          </Badge>
        </div>

        {loading && auditEvents.length === 0 ? (
          <TableSkeleton rows={4} cols={6} />
        ) : auditEvents.length === 0 ? (
          <EmptyState
            compact
            icon={Clock}
            title="No Audit Events Recorded Yet"
            description="Actions such as link creation, snapshotting, and outbox replays will appear here."
          />
        ) : (
          <div className="overflow-x-auto rounded-md border border-[#1C1C21]">
            <table className="w-full min-w-[720px] text-left text-xs text-zinc-200">
              <thead className="bg-[#0B0B0E] text-[10px] uppercase text-zinc-400 border-b border-[#1C1C21] font-mono">
                <tr>
                  <th className="py-2 px-3 sticky left-0 z-10 bg-[#0B0B0E]">Timestamp</th>
                  <th className="py-2 px-3">Event Type</th>
                  <th className="py-2 px-3">Entity</th>
                  <th className="py-2 px-3">Action</th>
                  <th className="py-2 px-3">Outcome</th>
                  <th className="py-2 px-3">Trace ID</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-[#1C1C21]">
                {auditEvents.map((ae) => (
                  <tr key={ae.id} className="bg-[#0E0E11] hover:bg-[#141418]">
                    <td className="py-2 px-3 sticky left-0 z-10 bg-inherit">
                      <RelativeTime value={ae.createdAt} />
                    </td>
                    <td className="py-2 px-3 font-mono text-xs text-zinc-100 whitespace-nowrap">
                      {ae.eventType}
                    </td>
                    <td className="py-2 px-3 font-mono text-[11px] text-zinc-300 whitespace-nowrap">
                      {ae.entityType}:
                      <TruncatedMonoId value={ae.entityId} length={8} />
                    </td>
                    <td className="py-2 px-3 text-xs font-medium text-zinc-100">{ae.action}</td>
                    <td className="py-2 px-3 text-xs">
                      <Badge
                        variant={ae.outcome === "SUCCESS" ? "success" : "destructive"}
                        className="font-mono text-[10px]"
                      >
                        {ae.outcome}
                      </Badge>
                    </td>
                    <td className="py-2 px-3">
                      <TruncatedMonoId value={ae.traceId} length={12} fallback="N/A" />
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </Card>

      <AuditExplorerPanel />

      {/* Collapsible Platform Internals */}
      <div className="rounded-lg border border-[#1C1C21] bg-[#0B0B0E]">
        <button
          type="button"
          onClick={() => setShowPlatformInternals((prev) => !prev)}
          aria-expanded={showPlatformInternals}
          className="flex w-full items-center justify-between gap-3 px-4 py-3 text-left hover:bg-[#141418]/60 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-zinc-400 transition-colors rounded-lg cursor-pointer"
        >
          <div className="flex items-center gap-2.5 min-w-0">
            <Server className="h-4 w-4 text-zinc-400 shrink-0" />
            <div className="min-w-0">
              <div className="text-xs font-semibold text-zinc-100">
                Platform Internals (Developer / SRE Mode)
              </div>
              <div className="text-[11px] text-zinc-400 truncate">
                Transactional Outbox queue metrics, Circuit Breaker Matrix, and Dead-Letter replay console
              </div>
            </div>
          </div>
          <div className="flex items-center gap-2 shrink-0">
            {(outboxStats?.deadLetter ?? 0) > 0 && (
              <Badge variant="destructive" className="font-mono text-[10px]">
                {outboxStats?.deadLetter} Dead Letters
              </Badge>
            )}
            {showPlatformInternals ? (
              <ChevronDown className="h-4 w-4 text-zinc-400" />
            ) : (
              <ChevronRight className="h-4 w-4 text-zinc-400" />
            )}
          </div>
        </button>

        {showPlatformInternals && (
          <div className="space-y-4 border-t border-[#1C1C21] p-4">
            <Card className="p-4 border-[#1C1C21] bg-[#0E0E11] space-y-2.5">
              <div className="flex items-center justify-between text-xs text-zinc-300">
                <span className="font-medium">Transactional Outbox</span>
                <Layers className="h-3.5 w-3.5 text-zinc-400" />
              </div>
              <div className="text-2xl font-semibold text-zinc-100 font-mono tabular-nums">
                {outboxStats?.totalUnpublished ?? 0}
                <span className="text-xs font-normal font-sans text-zinc-400 ml-1.5">unprocessed</span>
              </div>
              <div className="grid grid-cols-1 sm:grid-cols-3 gap-2 text-[11px] text-zinc-300 pt-2 border-t border-[#1C1C21] font-mono">
                <div className="flex justify-between">
                  <span className="text-zinc-400">Pending:</span>
                  <span>{outboxStats?.pending ?? 0}</span>
                </div>
                <div className="flex justify-between">
                  <span className="text-zinc-400">Retrying:</span>
                  <span className="text-amber-300">{outboxStats?.retrying ?? 0}</span>
                </div>
                <div className="flex justify-between">
                  <span className="text-zinc-400">Dead Letter:</span>
                  <span className={outboxStats && outboxStats.deadLetter > 0 ? "text-rose-300 font-semibold" : "text-emerald-300"}>
                    {outboxStats?.deadLetter ?? 0}
                  </span>
                </div>
              </div>
            </Card>

            <Card className="p-4 border-[#1C1C21] bg-[#0E0E11] space-y-3">
              <div className="pb-2 border-b border-[#1C1C21]">
                <CardTitle className="text-xs font-semibold text-zinc-100 flex items-center gap-2">
                  <Zap className="h-3.5 w-3.5 text-amber-400" />
                  Circuit Breaker Resilience Matrix
                </CardTitle>
                <CardDescription className="text-[11px] text-zinc-400 mt-0.5">
                  Fast-fail thresholds protecting microservices against downstream cascading degradation.
                </CardDescription>
              </div>
              {circuitBreakers.length === 0 ? (
                <div className="text-xs text-zinc-300 py-3 text-center font-mono">
                  All registered circuit breakers healthy (CLOSED, 0 consecutive failures).
                </div>
              ) : (
                <div className="grid grid-cols-1 md:grid-cols-3 gap-3">
                  {circuitBreakers.map((cb) => (
                    <div key={cb.serviceName} className="rounded-md border border-[#1C1C21] bg-[#141418] p-3 space-y-2">
                      <div className="flex items-center justify-between gap-2">
                        <span className="font-semibold text-xs text-zinc-100 truncate">{cb.serviceName}</span>
                        <Badge
                          variant={
                            cb.state === "CLOSED"
                              ? "success"
                              : cb.state === "HALF_OPEN"
                                ? "warning"
                                : "destructive"
                          }
                          className="font-mono text-[10px]"
                        >
                          {cb.state}
                        </Badge>
                      </div>
                      <div className="text-[11px] text-zinc-300 flex justify-between font-mono">
                        <span className="text-zinc-400">Consecutive Failures:</span>
                        <span>{cb.consecutiveFailures}</span>
                      </div>
                      <div className="text-[11px] text-zinc-300 flex justify-between font-mono">
                        <span className="text-zinc-400">Reset Timeout:</span>
                        <span>{cb.resetTimeoutSeconds}s</span>
                      </div>
                    </div>
                  ))}
                </div>
              )}
            </Card>

            <Card className="p-4 border-[#1C1C21] bg-[#0E0E11] space-y-3">
              <div className="flex flex-wrap items-center justify-between gap-2 pb-2 border-b border-[#1C1C21]">
                <div>
                  <CardTitle className="text-xs font-semibold text-zinc-100 flex items-center gap-2">
                    <RotateCcw className="h-3.5 w-3.5 text-rose-400" />
                    Dead-Letter Outbox Queue
                  </CardTitle>
                  <CardDescription className="text-[11px] text-zinc-400 mt-0.5">
                    Events exceeding max delivery retries preserved with full audit context for tenant-scoped replay.
                  </CardDescription>
                </div>
                <Badge variant="outline" className="font-mono text-[10px]">
                  {deadLetters.length} Dead Letters
                </Badge>
              </div>

              {deadLetters.length === 0 ? (
                <EmptyState
                  compact
                  icon={CheckCircle2}
                  title="No Poison-Pill Events"
                  description="All transactional outbox events published cleanly."
                />
              ) : (
                <div className="overflow-x-auto rounded-md border border-[#1C1C21]">
                  <table className="w-full min-w-[680px] text-left text-xs text-zinc-200">
                    <thead className="bg-[#0B0B0E] text-[10px] uppercase text-zinc-400 border-b border-[#1C1C21] font-mono">
                      <tr>
                        <th className="py-2 px-3 sticky left-0 z-10 bg-[#0B0B0E]">Event Type</th>
                        <th className="py-2 px-3">Aggregate ID</th>
                        <th className="py-2 px-3">Attempts</th>
                        <th className="py-2 px-3">Dead Letter At</th>
                        <th className="py-2 px-3">Last Error</th>
                        <th className="py-2 px-3 text-right">Action</th>
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-[#1C1C21]">
                      {deadLetters.map((event) => (
                        <tr key={event.id} className="bg-[#0E0E11] hover:bg-[#141418]">
                          <td className="py-2 px-3 sticky left-0 z-10 bg-inherit font-mono text-xs text-zinc-100 whitespace-nowrap">
                            {event.eventType}
                          </td>
                          <td className="py-2 px-3">
                            <TruncatedMonoId value={event.aggregateId} length={10} />
                          </td>
                          <td className="py-2 px-3 font-mono text-xs tabular-nums">
                            {event.attemptCount} / {event.maxAttempts}
                          </td>
                          <td className="py-2 px-3">
                            <RelativeTime value={event.deadLetterAt} fallback="N/A" />
                          </td>
                          <td className="py-2 px-3 text-xs text-rose-200 max-w-xs truncate" title={event.lastError}>
                            {event.lastError || "Unknown failure"}
                          </td>
                          <td className="py-2 px-3 text-right">
                            <Button
                              size="sm"
                              variant="outline"
                              onClick={() => void handleReplay(event.id)}
                              disabled={replayingId === event.id}
                              className="h-7 text-[11px]"
                            >
                              {replayingId === event.id ? "Replaying..." : "Safe Replay"}
                            </Button>
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              )}
            </Card>
          </div>
        )}
      </div>
    </div>
  );
}
