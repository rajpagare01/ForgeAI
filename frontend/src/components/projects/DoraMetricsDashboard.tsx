"use client";

import React, { useEffect, useState, useCallback, useRef } from "react";
import { Rocket, Clock, AlertOctagon, Wrench, RefreshCw } from "lucide-react";
import { apiClient, formatUserError } from "@/lib/api-client";
import { DoraMetricsSummary, formatMttrDuration, getDoraBandColorClass } from "@/lib/enterprise-helpers";
import { Card } from "@/components/ui/card";
import { Badge } from "@/components/ui/badge";
import { ErrorBanner } from "@/components/ui/error-banner";
import { KpiGridSkeleton } from "@/components/ui/skeleton";

interface Props {
  projectId: string;
  refreshSignal?: number;
}

export const DoraMetricsDashboard: React.FC<Props> = ({ projectId, refreshSignal = 0 }) => {
  const [windowDays, setWindowDays] = useState(30);
  const [metrics, setMetrics] = useState<DoraMetricsSummary | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const reqSeqRef = useRef(0);

  const loadMetrics = useCallback(async () => {
    if (!projectId) return;
    const seq = ++reqSeqRef.current;
    setLoading(true);
    setError(null);
    try {
      const res = await apiClient.get<DoraMetricsSummary>(
        `/api/v1/projects/${projectId}/dora-metrics?days=${windowDays}`
      );
      if (seq === reqSeqRef.current) {
        setMetrics(res);
      }
    } catch (err) {
      if (seq === reqSeqRef.current) {
        console.warn("Failed to load DORA metrics:", err);
        setMetrics(null);
        setError(formatUserError(err, "Unable to load DORA delivery metrics."));
      }
    } finally {
      if (seq === reqSeqRef.current) {
        setLoading(false);
      }
    }
  }, [projectId, windowDays]);

  useEffect(() => {
    void loadMetrics();
  }, [loadMetrics, refreshSignal]);

  const deployFreq = Number.isFinite(metrics?.deploymentFrequencyPerWeek)
    ? metrics!.deploymentFrequencyPerWeek.toFixed(2)
    : "0.00";
  const medianLead = Number.isFinite(metrics?.medianLeadTimeHours)
    ? metrics!.medianLeadTimeHours.toFixed(1)
    : "0.0";
  const avgLead = Number.isFinite(metrics?.averageLeadTimeHours)
    ? metrics!.averageLeadTimeHours.toFixed(1)
    : "0.0";
  const cfr = Number.isFinite(metrics?.changeFailureRatePct)
    ? metrics!.changeFailureRatePct.toFixed(1)
    : "0.0";

  return (
    <Card className="p-4 border-[#1C1C21] bg-[#0E0E11] space-y-3">
      <div className="flex items-center justify-between flex-wrap gap-2 border-b border-[#1C1C21] pb-2.5">
        <div className="flex items-center gap-2 flex-wrap">
          <Rocket className="h-4 w-4 text-sky-400" />
          <h3 className="text-xs font-semibold text-zinc-100 uppercase tracking-wider font-mono">
            DORA Delivery Performance
          </h3>
          {metrics && (
            <Badge className={`text-[10px] font-mono ${getDoraBandColorClass(metrics.performanceBand)}`}>
              OVERALL: {metrics.performanceBand}
            </Badge>
          )}
        </div>
        <div className="flex items-center gap-2">
          <select
            aria-label="DORA window days"
            value={windowDays}
            onChange={(e) => setWindowDays(Number(e.target.value))}
            className="h-7 rounded border border-[#26262C] bg-[#09090B] px-2 font-mono text-[11px] text-zinc-100 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-zinc-400/60"
          >
            <option value={7}>Last 7d</option>
            <option value={30}>Last 30d</option>
            <option value={90}>Last 90d</option>
          </select>
          <button
            type="button"
            onClick={() => void loadMetrics()}
            disabled={loading}
            aria-label="Refresh DORA metrics"
            title="Refresh DORA metrics"
            className="inline-flex h-7 w-7 items-center justify-center rounded border border-[#26262C] bg-[#141418] text-zinc-300 hover:bg-[#1C1C21] hover:text-white focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-zinc-400 disabled:opacity-50 cursor-pointer"
          >
            <RefreshCw className={`h-3 w-3 ${loading ? "animate-spin" : ""}`} />
          </button>
        </div>
      </div>

      {error && (
        <ErrorBanner message={error} onRetry={() => void loadMetrics()} retrying={loading} />
      )}

      {loading && !metrics ? (
        <KpiGridSkeleton count={4} />
      ) : !metrics ? (
        !error && (
          <div className="py-5 text-center text-xs text-zinc-400">
            Record production deployments to calculate DORA velocity benchmarks.
          </div>
        )
      ) : (
        <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-3">
          <div className="rounded border border-[#1C1C21] bg-[#141418] p-3 space-y-1.5">
            <div className="flex items-center justify-between text-[11px] text-zinc-400">
              <span>Deployment Frequency</span>
              <Rocket className="h-3.5 w-3.5 text-sky-400" />
            </div>
            <div className="font-mono text-lg font-semibold text-zinc-100 tabular-nums">
              {deployFreq}/wk
            </div>
            <div className="flex items-center justify-between text-[10px]">
              <span className="font-mono text-zinc-400">{metrics.totalProductionDeployments ?? 0} prod deploys</span>
              <Badge className={`text-[9px] font-mono ${getDoraBandColorClass(metrics.deploymentFrequencyBand)}`}>
                {metrics.deploymentFrequencyBand}
              </Badge>
            </div>
          </div>

          <div className="rounded border border-[#1C1C21] bg-[#141418] p-3 space-y-1.5">
            <div className="flex items-center justify-between text-[11px] text-zinc-400">
              <span>Lead Time for Changes</span>
              <Clock className="h-3.5 w-3.5 text-emerald-400" />
            </div>
            <div className="font-mono text-lg font-semibold text-zinc-100 tabular-nums">
              {medianLead}h median
            </div>
            <div className="flex items-center justify-between text-[10px]">
              <span className="font-mono text-zinc-400">Avg: {avgLead}h ({metrics.leadTimeSamples ?? 0})</span>
              <Badge className={`text-[9px] font-mono ${getDoraBandColorClass(metrics.leadTimeBand)}`}>
                {metrics.leadTimeBand}
              </Badge>
            </div>
          </div>

          <div className="rounded border border-[#1C1C21] bg-[#141418] p-3 space-y-1.5">
            <div className="flex items-center justify-between text-[11px] text-zinc-400">
              <span>Change Failure Rate</span>
              <AlertOctagon className="h-3.5 w-3.5 text-amber-400" />
            </div>
            <div className="font-mono text-lg font-semibold text-zinc-100 tabular-nums">
              {cfr}%
            </div>
            <div className="flex items-center justify-between text-[10px]">
              <span className="font-mono text-zinc-400">{metrics.failedProductionDeployments ?? 0} failed / incident</span>
              <Badge className={`text-[9px] font-mono ${getDoraBandColorClass(metrics.changeFailureRateBand)}`}>
                {metrics.changeFailureRateBand}
              </Badge>
            </div>
          </div>

          <div className="rounded border border-[#1C1C21] bg-[#141418] p-3 space-y-1.5">
            <div className="flex items-center justify-between text-[11px] text-zinc-400">
              <span>Mean Time to Recovery</span>
              <Wrench className="h-3.5 w-3.5 text-purple-400" />
            </div>
            <div className="font-mono text-lg font-semibold text-zinc-100 tabular-nums">
              {formatMttrDuration(metrics.medianMttrMinutes)}
            </div>
            <div className="flex items-center justify-between text-[10px]">
              <span className="font-mono text-zinc-400">
                {metrics.resolvedIncidentsCount ?? 0} resolved · {metrics.openIncidentsCount ?? 0} open
              </span>
              <Badge className={`text-[9px] font-mono ${getDoraBandColorClass(metrics.mttrBand)}`}>
                {metrics.mttrBand}
              </Badge>
            </div>
          </div>
        </div>
      )}
    </Card>
  );
};
