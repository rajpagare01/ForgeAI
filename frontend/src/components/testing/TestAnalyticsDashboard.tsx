"use client";

import React, { useState, useEffect, useCallback } from "react";
import {
  CoverageTrendPoint,
  DurationRegressionEntry,
  TestAnalyticsTrends,
  TestResultArtifact,
} from "@/types";
import { apiClient, formatUserError } from "@/lib/api-client";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from "@/components/ui/table";
import { Activity, Clock, Download, ImageIcon, Trash2, Upload, TrendingUp } from "lucide-react";

interface Props {
  workspaceId: string;
  repositoryFilter?: string;
}

export const TestAnalyticsDashboard: React.FC<Props> = ({ workspaceId, repositoryFilter }) => {
  const [trends, setTrends] = useState<TestAnalyticsTrends | null>(null);
  const [coverageTrends, setCoverageTrends] = useState<CoverageTrendPoint[]>([]);
  const [regressions, setRegressions] = useState<DurationRegressionEntry[]>([]);
  const [days, setDays] = useState<number>(30);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const loadAnalytics = useCallback(async () => {
    if (!workspaceId) return;
    setLoading(true);
    setError(null);
    try {
      const repoId = repositoryFilter && repositoryFilter !== "ALL" ? repositoryFilter : undefined;
      const [trendRes, covTrendRes, regRes] = await Promise.all([
        apiClient.getTestingAnalyticsTrends<TestAnalyticsTrends>({ repositoryId: repoId, days }),
        apiClient.getCoverageTrends<CoverageTrendPoint[]>(repoId),
        apiClient.getTestingDurationRegressions<DurationRegressionEntry[]>(repoId),
      ]);
      setTrends(trendRes);
      setCoverageTrends(Array.isArray(covTrendRes) ? covTrendRes : []);
      setRegressions(Array.isArray(regRes) ? regRes : []);
    } catch (err) {
      setError(formatUserError(err, "Unable to load QA analytics telemetry."));
    } finally {
      setLoading(false);
    }
  }, [workspaceId, repositoryFilter, days]);

  useEffect(() => {
    loadAnalytics();
  }, [loadAnalytics]);

  return (
    <div className="space-y-4">
      {error && (
        <div className="rounded-md border border-rose-900/60 bg-rose-950/20 p-3 text-xs text-rose-300">
          {error}
        </div>
      )}

      {/* KPI Row */}
      <div className="grid grid-cols-2 md:grid-cols-4 gap-3">
        <div className="rounded-lg border border-[#1C1C21] bg-[#0E0E11] p-3.5 space-y-1">
          <div className="text-xs text-zinc-400">Mean Time To Fix (MTTF)</div>
          <div className="text-xl font-semibold text-zinc-100 font-mono tabular-nums">
            {trends ? `${trends.mttfHours.toFixed(1)}h` : "—"}
          </div>
          <div className="text-[11px] text-zinc-500 font-mono">
            {trends?.resolvedBreakagesCount ?? 0} resolved breakage(s)
          </div>
        </div>
        <div className="rounded-lg border border-[#1C1C21] bg-[#0E0E11] p-3.5 space-y-1">
          <div className="text-xs text-zinc-400">Overall Pass Rate ({days}d)</div>
          <div className="text-xl font-semibold text-emerald-400 font-mono tabular-nums">
            {trends ? `${Number(trends.overallPassRatePct ?? 0).toFixed(1)}%` : "—"}
          </div>
          <div className="text-[11px] text-zinc-500 font-mono">{trends?.totalRuns ?? 0} run(s) analyzed</div>
        </div>
        <div className="rounded-lg border border-[#1C1C21] bg-[#0E0E11] p-3.5 space-y-1">
          <div className="text-xs text-zinc-400">Duration Regressions</div>
          <div className={`text-xl font-semibold font-mono tabular-nums ${regressions.length > 0 ? "text-amber-300" : "text-zinc-100"}`}>
            {regressions.length}
          </div>
          <div className="text-[11px] text-zinc-500 font-mono">&gt; 2.5x historical p95 (&ge;500ms)</div>
        </div>
        <div className="rounded-lg border border-[#1C1C21] bg-[#0E0E11] p-3.5 space-y-1">
          <div className="text-xs text-zinc-400">Latest Line Coverage</div>
          <div className="text-xl font-semibold text-sky-300 font-mono tabular-nums">
            {coverageTrends[0] ? `${Number(coverageTrends[0].lineCoveragePct).toFixed(1)}%` : "—"}
          </div>
          <div className="text-[11px] text-zinc-500 font-mono">{coverageTrends.length} coverage snapshot(s)</div>
        </div>
      </div>

      {/* Charts + Window Selector */}
      <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
        <Card className="border-[#1C1C21] bg-[#0E0E11]">
          <CardHeader className="pb-2 flex flex-row items-center justify-between">
            <div>
              <CardTitle className="text-sm flex items-center gap-2 text-zinc-100">
                <TrendingUp className="h-4 w-4 text-emerald-400" />
                Daily Pass Rate &amp; Coverage Trend
              </CardTitle>
              <CardDescription className="text-xs">
                Historical stability across recent CI runs
              </CardDescription>
            </div>
            <select
              aria-label="Analytics Window Days"
              value={days}
              onChange={(e) => setDays(Number(e.target.value))}
              className="bg-[#09090B] border border-[#26262C] rounded px-2 py-1 text-xs text-zinc-200"
            >
              <option value={7}>7 days</option>
              <option value={30}>30 days</option>
              <option value={90}>90 days</option>
            </select>
          </CardHeader>
          <CardContent className="space-y-3 text-xs">
            {loading && !trends ? (
              <div className="py-6 text-center text-zinc-500">Loading trend telemetry...</div>
            ) : !trends || trends.dailyTrends.length === 0 ? (
              <div className="py-6 text-center text-zinc-500">No historical runs inside selected window.</div>
            ) : (
              <div className="space-y-1.5 max-h-56 overflow-y-auto">
                {trends.dailyTrends.map((d) => (
                  <div key={d.date} className="flex items-center gap-2 font-mono text-[11px]">
                    <span className="w-24 text-zinc-400 shrink-0">{d.date}</span>
                    <div className="flex-1 h-2 rounded bg-zinc-800 overflow-hidden">
                      <div
                        className={`h-full ${Number(d.passRatePct) >= 90 ? "bg-emerald-500" : "bg-amber-400"}`}
                        style={{ width: `${Math.min(100, Math.max(0, Number(d.passRatePct)))}%` }}
                      />
                    </div>
                    <span className="w-14 text-right text-zinc-200">{Number(d.passRatePct).toFixed(0)}%</span>
                    <span className="w-16 text-right text-zinc-500">{d.totalRuns}r</span>
                  </div>
                ))}
              </div>
            )}

            {trends && trends.topFailingRequirements.length > 0 && (
              <div className="pt-2 border-t border-[#1C1C21] space-y-1">
                <div className="text-[11px] font-semibold text-zinc-300">Top Failing Requirements</div>
                <div className="flex flex-wrap gap-1.5">
                  {trends.topFailingRequirements.map((req) => (
                    <Badge key={req.requirementKey} variant="destructive" className="text-[10px] font-mono">
                      {req.requirementKey}: {req.failedCount}/{req.totalExecutions} ({Number(req.failureRatePct).toFixed(0)}%)
                    </Badge>
                  ))}
                </div>
              </div>
            )}
          </CardContent>
        </Card>

        {/* Duration Regressions Alert Table */}
        <Card className="border-[#1C1C21] bg-[#0E0E11]">
          <CardHeader className="pb-2">
            <CardTitle className="text-sm flex items-center gap-2 text-zinc-100">
              <Clock className="h-4 w-4 text-amber-400" />
              Duration Regression Alerts
            </CardTitle>
            <CardDescription className="text-xs">
              Tests slowing beyond 2.5x historical p95 (&ge; 500ms)
            </CardDescription>
          </CardHeader>
          <CardContent className="text-xs">
            {regressions.length === 0 ? (
              <div className="py-8 text-center text-zinc-500">
                No latency regressions detected across recent test executions.
              </div>
            ) : (
              <div className="max-h-60 overflow-y-auto border border-[#1C1C21] rounded">
                <Table>
                  <TableHeader className="bg-[#141418]">
                    <TableRow className="border-[#1C1C21]">
                      <TableHead className="text-[11px]">Test Case</TableHead>
                      <TableHead className="text-[11px]">Latest</TableHead>
                      <TableHead className="text-[11px]">p95</TableHead>
                      <TableHead className="text-[11px] text-right">Slowdown</TableHead>
                    </TableRow>
                  </TableHeader>
                  <TableBody>
                    {regressions.map((r) => (
                      <TableRow key={r.testCaseId} className="border-[#1C1C21]">
                        <TableCell className="font-mono text-[11px] text-zinc-200 truncate max-w-[180px]">
                          {r.testCaseName}
                        </TableCell>
                        <TableCell className="font-mono text-[11px] text-amber-300">
                          {r.latestDurationMs}ms
                        </TableCell>
                        <TableCell className="font-mono text-[11px] text-zinc-400">
                          {r.historicalP95Ms}ms
                        </TableCell>
                        <TableCell className="text-right">
                          <Badge variant="outline" className="text-[10px] font-mono text-amber-300 border-amber-800/60">
                            {r.slowdownRatio.toFixed(1)}x
                          </Badge>
                        </TableCell>
                      </TableRow>
                    ))}
                  </TableBody>
                </Table>
              </div>
            )}
          </CardContent>
        </Card>
      </div>
    </div>
  );
};

interface ArtifactViewerProps {
  runId: string;
  resultId: string;
}

export const TestResultArtifactViewer: React.FC<ArtifactViewerProps> = ({ runId, resultId }) => {
  const [artifacts, setArtifacts] = useState<TestResultArtifact[]>([]);
  const [previewUrlMap, setPreviewUrlMap] = useState<Record<string, string>>({});
  const [uploading, setUploading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const loadArtifacts = useCallback(async () => {
    try {
      const list = await apiClient.listTestResultArtifacts<TestResultArtifact[]>(runId, resultId);
      setArtifacts(Array.isArray(list) ? list : []);
    } catch {
      setArtifacts([]);
    }
  }, [runId, resultId]);

  useEffect(() => {
    loadArtifacts();
  }, [loadArtifacts]);

  useEffect(() => {
    return () => {
      Object.values(previewUrlMap).forEach((url) => URL.revokeObjectURL(url));
    };
  }, [previewUrlMap]);

  const handleUpload = async (file: File | undefined) => {
    if (!file) return;
    setUploading(true);
    setError(null);
    try {
      await apiClient.uploadTestResultArtifact(runId, resultId, file);
      await loadArtifacts();
    } catch (err) {
      setError(formatUserError(err, "Unable to upload evidence artifact."));
    } finally {
      setUploading(false);
    }
  };

  const handlePreviewImage = async (artifact: TestResultArtifact) => {
    if (previewUrlMap[artifact.id]) return;
    try {
      const blob = await apiClient.downloadTestResultArtifact(artifact.id);
      const url = URL.createObjectURL(blob);
      setPreviewUrlMap((prev) => ({ ...prev, [artifact.id]: url }));
    } catch (err) {
      setError(formatUserError(err, "Unable to load screenshot preview."));
    }
  };

  const handleDownload = async (artifact: TestResultArtifact) => {
    try {
      const blob = await apiClient.downloadTestResultArtifact(artifact.id);
      const url = URL.createObjectURL(blob);
      const a = document.createElement("a");
      a.href = url;
      a.download = artifact.fileName;
      a.click();
      URL.revokeObjectURL(url);
    } catch (err) {
      setError(formatUserError(err, "Unable to download artifact."));
    }
  };

  const handleDelete = async (artifactId: string) => {
    try {
      await apiClient.deleteTestResultArtifact(artifactId);
      await loadArtifacts();
    } catch (err) {
      setError(formatUserError(err, "Unable to delete artifact."));
    }
  };

  return (
    <div className="pt-2 border-t border-[#1C1C21] space-y-2">
      <div className="flex items-center justify-between gap-2">
        <span className="text-[11px] font-medium text-zinc-400 flex items-center gap-1">
          <Activity className="h-3 w-3" /> Evidence Artifacts ({artifacts.length})
        </span>
        <label className="inline-flex items-center gap-1 text-[11px] text-zinc-300 cursor-pointer hover:text-zinc-100">
          <Upload className="h-3 w-3" />
          <span>{uploading ? "Uploading..." : "Attach Screenshot / Trace"}</span>
          <Input
            type="file"
            className="hidden"
            onChange={(e) => handleUpload(e.target.files?.[0])}
          />
        </label>
      </div>

      {error && <div className="text-[11px] text-rose-400">{error}</div>}

      {artifacts.map((art) => (
        <div key={art.id} className="p-2 rounded bg-[#09090B] border border-[#26262C] space-y-1.5">
          <div className="flex items-center justify-between gap-2 text-[11px]">
            <span className="font-mono text-zinc-300 truncate">{art.fileName}</span>
            <div className="flex items-center gap-1 shrink-0">
              {art.contentType.startsWith("image/") && !previewUrlMap[art.id] && (
                <Button
                  type="button"
                  size="sm"
                  variant="ghost"
                  onClick={() => handlePreviewImage(art)}
                  className="h-6 px-1.5 text-[10px]"
                >
                  <ImageIcon className="h-3 w-3 mr-1" /> Preview
                </Button>
              )}
              <Button
                type="button"
                size="sm"
                variant="ghost"
                onClick={() => handleDownload(art)}
                className="h-6 px-1.5 text-[10px]"
              >
                <Download className="h-3 w-3" />
              </Button>
              <Button
                type="button"
                size="sm"
                variant="ghost"
                onClick={() => handleDelete(art.id)}
                className="h-6 px-1.5 text-[10px] text-rose-400"
              >
                <Trash2 className="h-3 w-3" />
              </Button>
            </div>
          </div>
          {previewUrlMap[art.id] && (
            // eslint-disable-next-line @next/next/no-img-element
            <img
              src={previewUrlMap[art.id]}
              alt={art.fileName}
              className="max-h-48 rounded border border-[#26262C] object-contain"
            />
          )}
        </div>
      ))}
    </div>
  );
};
