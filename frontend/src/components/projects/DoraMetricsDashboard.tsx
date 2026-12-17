"use client";

import React, { useEffect, useState, useCallback } from "react";
import { Rocket, Clock, AlertOctagon, Wrench, RefreshCw } from "lucide-react";
import { apiClient } from "@/lib/api-client";
import { DoraMetricsSummary, formatMttrDuration, getDoraBandColorClass } from "@/lib/enterprise-helpers";
import { Card } from "@/components/ui/card";
import { Badge } from "@/components/ui/badge";

interface Props {
  projectId: string;
  refreshSignal?: number;
}

export const DoraMetricsDashboard: React.FC<Props> = ({ projectId, refreshSignal = 0 }) => {
  const [windowDays, setWindowDays] = useState(30);
  const [metrics, setMetrics] = useState<DoraMetricsSummary | null>(null);
  const [loading, setLoading] = useState(false);

  const loadMetrics = useCallback(async () => {
    if (!projectId) return;
    setLoading(true);
    try {
      const res = await apiClient.get<DoraMetricsSummary>(
        `/api/v1/projects/${projectId}/dora-metrics?days=${windowDays}`
      );
      setMetrics(res);
    } catch {
      setMetrics(null);
    } finally {
      setLoading(false);
    }
  }, [projectId, windowDays]);

  useEffect(() => {
    void loadMetrics();
  }, [loadMetrics, refreshSignal]);

  return (
    <Card className="p-4 border-[#1C1C21] bg-[#0E0E11] space-y-3">
      <div className="flex items-center justify-between flex-wrap gap-2 border-b border-[#1C1C21] pb-2.5">
        <div className="flex items-center gap-2">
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
            className="h-7 rounded border border-[#26262C] bg-[#09090B] px-2 font-mono text-[11px] text-zinc-200"
          >
            <option value={7}>Last 7d</option>
            <option value={30}>Last 30d</option>
            <option value={90}>Last 90d</option>
          </select>
          <button
            type="button"
            onClick={() => void loadMetrics()}
            disabled={loading}
            className="inline-flex h-7 items-center gap-1 rounded border border-[#26262C] bg-[#141418] px-2 text-[11px] text-zinc-300 hover:bg-[#1C1C21] cursor-pointer"
          >
            <RefreshCw className={`h-3 w-3 ${loading ? "animate-spin" : ""}`} />
          </button>
        </div>
      </div>

      {!metrics ? (
        <div className="py-4 text-center text-xs text-zinc-500">
          {loading ? "Computing DORA delivery metrics..." : "Record production deployments to calculate DORA velocity benchmarks."}
        </div>
      ) : (
        <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-3">
          <div className="rounded border border-[#1C1C21] bg-[#141418] p-3 space-y-1.5">
            <div className="flex items-center justify-between text-[11px] text-zinc-400">
              <span>Deployment Frequency</span>
              <Rocket className="h-3.5 w-3.5 text-sky-400" />
            </div>
            <div className="font-mono text-lg font-semibold text-zinc-100 tabular-nums">
              {metrics.deploymentFrequencyPerWeek.toFixed(2)}/wk
            </div>
            <div className="flex items-center justify-between text-[10px]">
              <span className="font-mono text-zinc-500">{metrics.totalProductionDeployments} prod deploys</span>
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
              {metrics.medianLeadTimeHours.toFixed(1)}h median
            </div>
            <div className="flex items-center justify-between text-[10px]">
              <span className="font-mono text-zinc-500">Avg: {metrics.averageLeadTimeHours.toFixed(1)}h ({metrics.leadTimeSamples})</span>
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
              {metrics.changeFailureRatePct.toFixed(1)}%
            </div>
            <div className="flex items-center justify-between text-[10px]">
              <span className="font-mono text-zinc-500">{metrics.failedProductionDeployments} failed / incident</span>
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
              <span className="font-mono text-zinc-500">
                {metrics.resolvedIncidentsCount} resolved · {metrics.openIncidentsCount} open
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
