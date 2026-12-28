"use client";

import React, { useState, useEffect, useCallback, useRef } from "react";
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
import { ErrorBanner } from "@/components/ui/error-banner";
import { ConfirmDialog } from "@/components/ui/confirm-dialog";
import { KpiGridSkeleton, Skeleton } from "@/components/ui/skeleton";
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
  const reqSeqRef = useRef(0);

  const loadAnalytics = useCallback(async () => {
    if (!workspaceId) return;
    const seq = ++reqSeqRef.current;
    setLoading(true);
    setError(null);
    try {
      const repoId = repositoryFilter && repositoryFilter !== "ALL" ? repositoryFilter : undefined;
      const [trendRes, covTrendRes, regRes] = await Promise.all([
        apiClient.getTestingAnalyticsTrends<TestAnalyticsTrends>({ repositoryId: repoId, days }),
        apiClient.getCoverageTrends<CoverageTrendPoint[]>(repoId),
        apiClient.getTestingDurationRegressions<DurationRegressionEntry[]>(repoId),
      ]);
      if (seq !== reqSeqRef.current) return;
      setTrends(trendRes);
      setCoverageTrends(Array.isArray(covTrendRes) ? covTrendRes : []);
      setRegressions(Array.isArray(regRes) ? regRes : []);
    } catch (err) {
      if (seq === reqSeqRef.current) {
        setError(formatUserError(err, "Unable to load QA analytics telemetry."));
      }
    } finally {
      if (seq === reqSeqRef.current) {
        setLoading(false);
      }
    }
  }, [workspaceId, repositoryFilter, days]);

  useEffect(() => {
    void loadAnalytics();
  }, [loadAnalytics]);

  const mttfText =
    trends && Number.isFinite(trends.mttfHours) ? `${Number(trends.mttfHours).toFixed(1)}h` : "—";
  const passRateText =
    trends && Number.isFinite(trends.overallPassRatePct)
      ? `${Number(trends.overallPassRatePct).toFixed(1)}%`
      : "—";
  const latestCovText =
    coverageTrends[0] && Number.isFinite(Number(coverageTrends[0].lineCoveragePct))
      ? `${Number(coverageTrends[0].lineCoveragePct).toFixed(1)}%`
      : "—";

  return (
    <div className="space-y-4">
      {error && (
        <ErrorBanner message={error} onRetry={() => void loadAnalytics()} retrying={loading} />
      )}

      {/* KPI Row */}
      {loading && !trends ? (
        <KpiGridSkeleton count={4} />
      ) : (
        <div className="grid grid-cols-1 sm:grid-cols-2 md:grid-cols-4 gap-3">
          <div className="rounded-lg border border-[#1C1C21] bg-[#0E0E11] p-3.5 space-y-1">
            <div className="text-xs text-zinc-400">Mean Time To Fix (MTTF)</div>
            <div className="text-xl font-semibold text-zinc-100 font-mono tabular-nums">
              {mttfText}
            </div>
            <div className="text-[11px] text-zinc-400 font-mono">
              {trends?.resolvedBreakagesCount ?? 0} resolved breakage(s)
            </div>
          </div>
          <div className="rounded-lg border border-[#1C1C21] bg-[#0E0E11] p-3.5 space-y-1">
            <div className="text-xs text-zinc-400">Overall Pass Rate ({days}d)</div>
            <div className="text-xl font-semibold text-emerald-300 font-mono tabular-nums">
              {passRateText}
            </div>
            <div className="text-[11px] text-zinc-400 font-mono">{trends?.totalRuns ?? 0} run(s) analyzed</div>
          </div>
          <div className="rounded-lg border border-[#1C1C21] bg-[#0E0E11] p-3.5 space-y-1">
            <div className="text-xs text-zinc-400">Duration Regressions</div>
            <div className={`text-xl font-semibold font-mono tabular-nums ${regressions.length > 0 ? "text-amber-300" : "text-zinc-100"}`}>
              {regressions.length}
            </div>
            <div className="text-[11px] text-zinc-400 font-mono">&gt; 2.5x historical p95 (&ge;500ms)</div>
          </div>
          <div className="rounded-lg border border-[#1C1C21] bg-[#0E0E11] p-3.5 space-y-1">
            <div className="text-xs text-zinc-400">Latest Line Coverage</div>
            <div className="text-xl font-semibold text-sky-300 font-mono tabular-nums">
              {latestCovText}
            </div>
            <div className="text-[11px] text-zinc-400 font-mono">{coverageTrends.length} coverage snapshot(s)</div>
          </div>
        </div>
      )}

      {/* Charts + Window Selector */}
      <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
        <Card className="border-[#1C1C21] bg-[#0E0E11]">
          <CardHeader className="pb-2 flex flex-row items-center justify-between gap-2">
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
              className="bg-[#09090B] border border-[#26262C] rounded px-2 py-1 text-xs text-zinc-100 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-zinc-400/60"
            >
              <option value={7}>7 days</option>
              <option value={30}>30 days</option>
              <option value={90}>90 days</option>
            </select>
          </CardHeader>
          <CardContent className="space-y-3 text-xs">
            {loading && !trends ? (
              <div className="space-y-2 py-2">
                {Array.from({ length: 4 }).map((_, i) => (
                  <Skeleton key={i} className="h-4 w-full" />
                ))}
              </div>
            ) : !trends || !Array.isArray(trends.dailyTrends) || trends.dailyTrends.length === 0 ? (
              <div className="py-6 text-center text-zinc-400">No historical runs inside selected window.</div>
            ) : (
              <div className="space-y-1.5 max-h-56 overflow-y-auto pr-1">
                {trends.dailyTrends.map((d) => {
                  const pct = Number.isFinite(Number(d.passRatePct)) ? Number(d.passRatePct) : 0;
                  return (
                    <div key={d.date} className="flex items-center gap-2 font-mono text-[11px]">
                      <span className="w-24 text-zinc-300 shrink-0">{d.date}</span>
                      <div className="flex-1 h-2 rounded bg-zinc-800 overflow-hidden">
                        <div
                          className={`h-full ${pct >= 90 ? "bg-emerald-500" : "bg-amber-400"}`}
                          style={{ width: `${Math.min(100, Math.max(0, pct))}%` }}
                        />
                      </div>
                      <span className="w-12 text-right text-zinc-100 tabular-nums">{pct.toFixed(0)}%</span>
                      <span className="w-12 text-right text-zinc-400 tabular-nums">{d.totalRuns ?? 0}r</span>
                    </div>
                  );
                })}
              </div>
            )}

            {trends && Array.isArray(trends.topFailingRequirements) && trends.topFailingRequirements.length > 0 && (
              <div className="pt-2 border-t border-[#1C1C21] space-y-1.5">
                <div className="text-[11px] font-semibold text-zinc-200">Top Failing Requirements</div>
                <div className="flex flex-wrap gap-1.5">
                  {trends.topFailingRequirements.map((req) => (
                    <Badge key={req.requirementKey} variant="destructive" className="text-[10px] font-mono">
                      {req.requirementKey}: {req.failedCount}/{req.totalExecutions} ({Number(req.failureRatePct ?? 0).toFixed(0)}%)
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
              <div className="py-8 text-center text-zinc-400">
                No latency regressions detected across recent test executions.
              </div>
            ) : (
              <div className="max-h-60 overflow-auto">
                <Table>
                  <TableHeader>
                    <TableRow>
                      <TableHead className="text-[11px]">Test Case</TableHead>
                      <TableHead className="text-[11px]">Latest</TableHead>
                      <TableHead className="text-[11px]">p95</TableHead>
                      <TableHead className="text-[11px] text-right">Slowdown</TableHead>
                    </TableRow>
                  </TableHeader>
                  <TableBody>
                    {regressions.map((r) => (
                      <TableRow key={r.testCaseId}>
                        <TableCell className="font-mono text-[11px] text-zinc-100 truncate max-w-[180px]" title={r.testCaseName}>
                          {r.testCaseName}
                        </TableCell>
                        <TableCell className="font-mono text-[11px] text-amber-300 tabular-nums">
                          {r.latestDurationMs}ms
                        </TableCell>
                        <TableCell className="font-mono text-[11px] text-zinc-300 tabular-nums">
                          {r.historicalP95Ms}ms
                        </TableCell>
                        <TableCell className="text-right">
                          <Badge variant="warning" className="text-[10px] font-mono tabular-nums">
                            {Number.isFinite(Number(r.slowdownRatio)) ? `${Number(r.slowdownRatio).toFixed(1)}x` : "—"}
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
  const previewUrlsRef = useRef<Record<string, string>>({});
  const [uploading, setUploading] = useState(false);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [pendingDelete, setPendingDelete] = useState<TestResultArtifact | null>(null);
  const [deleting, setDeleting] = useState(false);
  const reqSeqRef = useRef(0);

  const loadArtifacts = useCallback(async () => {
    const seq = ++reqSeqRef.current;
    setLoadError(null);
    try {
      const list = await apiClient.listTestResultArtifacts<TestResultArtifact[]>(runId, resultId);
      if (seq === reqSeqRef.current) {
        setArtifacts(Array.isArray(list) ? list : []);
      }
    } catch (err) {
      if (seq === reqSeqRef.current) {
        console.warn("Failed to load test result artifacts:", err);
        setLoadError(formatUserError(err, "Unable to load evidence artifacts."));
        setArtifacts([]);
      }
    }
  }, [runId, resultId]);

  useEffect(() => {
    void loadArtifacts();
  }, [loadArtifacts]);

  // Revoke object URLs only when the component unmounts — never when adding a new preview
  useEffect(() => {
    const urlsRef = previewUrlsRef;
    return () => {
      Object.values(urlsRef.current).forEach((url) => URL.revokeObjectURL(url));
      urlsRef.current = {};
    };
  }, []);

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
    if (previewUrlsRef.current[artifact.id]) return;
    setError(null);
    try {
      const blob = await apiClient.downloadTestResultArtifact(artifact.id);
      const url = URL.createObjectURL(blob);
      previewUrlsRef.current = { ...previewUrlsRef.current, [artifact.id]: url };
      setPreviewUrlMap((prev) => ({ ...prev, [artifact.id]: url }));
    } catch (err) {
      setError(formatUserError(err, "Unable to load screenshot preview."));
    }
  };

  const handleDownload = async (artifact: TestResultArtifact) => {
    setError(null);
    try {
      const blob = await apiClient.downloadTestResultArtifact(artifact.id);
      const url = URL.createObjectURL(blob);
      const a = document.createElement("a");
      a.href = url;
      a.download = artifact.fileName;
      document.body.appendChild(a);
      a.click();
      a.remove();
      URL.revokeObjectURL(url);
    } catch (err) {
      setError(formatUserError(err, "Unable to download artifact."));
    }
  };

  const handleConfirmDelete = async () => {
    if (!pendingDelete) return;
    setDeleting(true);
    setError(null);
    try {
      await apiClient.deleteTestResultArtifact(pendingDelete.id);
      const revoked = previewUrlsRef.current[pendingDelete.id];
      if (revoked) {
        URL.revokeObjectURL(revoked);
        const next = { ...previewUrlsRef.current };
        delete next[pendingDelete.id];
        previewUrlsRef.current = next;
        setPreviewUrlMap(next);
      }
      setPendingDelete(null);
      await loadArtifacts();
    } catch (err) {
      setError(formatUserError(err, "Unable to delete artifact."));
    } finally {
      setDeleting(false);
    }
  };

  return (
    <div className="pt-2 border-t border-[#1C1C21] space-y-2">
      <div className="flex items-center justify-between gap-2">
        <span className="text-[11px] font-medium text-zinc-300 flex items-center gap-1">
          <Activity className="h-3 w-3" /> Evidence Artifacts ({artifacts.length})
        </span>
        <label className="inline-flex items-center gap-1 text-[11px] text-zinc-200 cursor-pointer hover:text-white">
          <Upload className="h-3 w-3" />
          <span>{uploading ? "Uploading..." : "Attach Screenshot / Trace"}</span>
          <Input
            type="file"
            aria-label="Attach screenshot or trace file"
            className="sr-only"
            disabled={uploading}
            onChange={(e) => {
              void handleUpload(e.target.files?.[0]);
              e.target.value = "";
            }}
          />
        </label>
      </div>

      {loadError && <ErrorBanner message={loadError} onRetry={() => void loadArtifacts()} />}
      {error && <div role="alert" className="text-[11px] text-rose-300">{error}</div>}

      {artifacts.map((art) => (
        <div key={art.id} className="p-2 rounded bg-[#09090B] border border-[#26262C] space-y-1.5">
          <div className="flex items-center justify-between gap-2 text-[11px]">
            <span className="font-mono text-zinc-200 truncate">{art.fileName}</span>
            <div className="flex items-center gap-1 shrink-0">
              {art.contentType?.startsWith("image/") && !previewUrlMap[art.id] && (
                <Button
                  type="button"
                  size="sm"
                  variant="ghost"
                  onClick={() => void handlePreviewImage(art)}
                  className="h-6 px-1.5 text-[10px]"
                  aria-label={`Preview ${art.fileName}`}
                >
                  <ImageIcon className="h-3 w-3 mr-1" /> Preview
                </Button>
              )}
              <Button
                type="button"
                size="sm"
                variant="ghost"
                onClick={() => void handleDownload(art)}
                className="h-6 px-1.5 text-[10px]"
                aria-label={`Download ${art.fileName}`}
              >
                <Download className="h-3 w-3" />
              </Button>
              <Button
                type="button"
                size="sm"
                variant="ghost"
                onClick={() => setPendingDelete(art)}
                className="h-6 px-1.5 text-[10px] text-rose-300 hover:text-rose-200"
                aria-label={`Delete ${art.fileName}`}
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

      <ConfirmDialog
        open={Boolean(pendingDelete)}
        onOpenChange={(next) => !next && setPendingDelete(null)}
        title="Delete evidence artifact?"
        description={
          <>
            Permanently remove <span className="font-mono text-zinc-100">{pendingDelete?.fileName}</span> from this test result?
          </>
        }
        confirmLabel="Delete Artifact"
        isPending={deleting}
        onConfirm={handleConfirmDelete}
      />
    </div>
  );
};
