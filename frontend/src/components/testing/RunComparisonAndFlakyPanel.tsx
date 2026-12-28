"use client";

import React, { useState, useEffect, useCallback } from "react";
import { FlakyTestSummary, TestRun, TestRunComparison } from "@/types";
import { apiClient, formatUserError } from "@/lib/api-client";
import {
  applyQuarantineToggleState,
  filterFlakyTests,
  groupRunComparisonDiff,
} from "@/lib/testing-qa-helpers";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Badge } from "@/components/ui/badge";
import {
  Dialog,
  DialogClose,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog";
import { AlertTriangle, GitCompare, ShieldAlert, ShieldCheck, Loader2 } from "lucide-react";

interface Props {
  workspaceId: string;
  runs: TestRun[];
  repositoryFilter?: string;
  onNotify?: (message: string) => void;
}

export const RunComparisonAndFlakyPanel: React.FC<Props> = ({
  workspaceId,
  runs,
  repositoryFilter,
  onNotify,
}) => {
  const [targetRunId, setTargetRunId] = useState<string>(runs[0]?.id || "");
  const [baselineRunId, setBaselineRunId] = useState<string>(runs[1]?.id || "");
  const [comparison, setComparison] = useState<TestRunComparison | null>(null);
  const [comparing, setComparing] = useState(false);
  const [diffQuery, setDiffQuery] = useState("");

  const [flakyTests, setFlakyTests] = useState<FlakyTestSummary[]>([]);
  const [flakySearch, setFlakySearch] = useState("");
  const [hideQuarantined, setHideQuarantined] = useState(false);
  const [loadingFlaky, setLoadingFlaky] = useState(false);
  const [error, setError] = useState<string | null>(null);

  // Quarantine modal state
  const [quarantineTarget, setQuarantineTarget] = useState<FlakyTestSummary | null>(null);
  const [quarantineReason, setQuarantineReason] = useState("");
  const [savingQuarantine, setSavingQuarantine] = useState(false);

  useEffect(() => {
    if (runs.length >= 2 && (!targetRunId || !baselineRunId)) {
      setTargetRunId(runs[0].id);
      setBaselineRunId(runs[1].id);
    }
  }, [runs, targetRunId, baselineRunId]);

  const loadFlakyTests = useCallback(async () => {
    if (!workspaceId) return;
    setLoadingFlaky(true);
    try {
      const repoId = repositoryFilter && repositoryFilter !== "ALL" ? repositoryFilter : undefined;
      const list = await apiClient.listFlakyTests<FlakyTestSummary[]>({
        repositoryId: repoId,
        includeQuarantined: true,
      });
      setFlakyTests(Array.isArray(list) ? list : []);
    } catch (err) {
      setError(formatUserError(err, "Failed to load flaky tests leaderboard."));
    } finally {
      setLoadingFlaky(false);
    }
  }, [workspaceId, repositoryFilter]);

  useEffect(() => {
    loadFlakyTests();
  }, [loadFlakyTests]);

  const handleCompare = async () => {
    if (!targetRunId || !baselineRunId) return;
    setComparing(true);
    setError(null);
    try {
      const diff = await apiClient.compareTestRuns<TestRunComparison>(targetRunId, baselineRunId);
      setComparison(diff);
    } catch (err) {
      setError(formatUserError(err, "Unable to compare selected test runs."));
    } finally {
      setComparing(false);
    }
  };

  const handleConfirmQuarantine = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!quarantineTarget) return;
    setSavingQuarantine(true);
    try {
      await apiClient.quarantineTestCase(quarantineTarget.testCaseId, quarantineReason);
      setFlakyTests((prev) =>
        applyQuarantineToggleState(prev, quarantineTarget.testCaseId, true, quarantineReason)
      );
      onNotify?.(`Quarantined "${quarantineTarget.testCaseName}".`);
      setQuarantineTarget(null);
      setQuarantineReason("");
    } catch (err) {
      setError(formatUserError(err, "Unable to quarantine test case."));
    } finally {
      setSavingQuarantine(false);
    }
  };

  const handleUnquarantine = async (item: FlakyTestSummary) => {
    try {
      await apiClient.unquarantineTestCase(item.testCaseId);
      setFlakyTests((prev) => applyQuarantineToggleState(prev, item.testCaseId, false, null));
      onNotify?.(`Removed quarantine for "${item.testCaseName}".`);
    } catch (err) {
      setError(formatUserError(err, "Unable to unquarantine test case."));
    }
  };

  const grouped = groupRunComparisonDiff(comparison, { query: diffQuery });
  const visibleFlaky = filterFlakyTests(flakyTests, {
    search: flakySearch,
    hideQuarantined,
  });

  return (
    <div className="space-y-4">
      {error && (
        <div className="rounded-md border border-rose-900/60 bg-rose-950/20 p-3 text-xs text-rose-300">
          {error}
        </div>
      )}

      <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
        {/* Run-to-Run Comparison */}
        <Card className="border-[#1C1C21] bg-[#0E0E11]">
          <CardHeader className="pb-3">
            <CardTitle className="text-sm flex items-center gap-2 text-zinc-100">
              <GitCompare className="h-4 w-4 text-zinc-400" />
              Run-to-Run Regression Diff
            </CardTitle>
            <CardDescription className="text-xs">
              Compare runs for new failures, fixed cases, and clustered fingerprints
            </CardDescription>
          </CardHeader>
          <CardContent className="space-y-3">
            <div className="grid grid-cols-1 sm:grid-cols-3 gap-2">
              <select
                aria-label="Target Run"
                value={targetRunId}
                onChange={(e) => setTargetRunId(e.target.value)}
                className="bg-[#09090B] border border-[#26262C] rounded-md p-1.5 text-xs text-zinc-200"
              >
                <option value="">Target Run...</option>
                {runs.slice(0, 25).map((r) => (
                  <option key={r.id} value={r.id}>
                    {r.commitSha.slice(0, 7)} ({r.status})
                  </option>
                ))}
              </select>
              <select
                aria-label="Baseline Run"
                value={baselineRunId}
                onChange={(e) => setBaselineRunId(e.target.value)}
                className="bg-[#09090B] border border-[#26262C] rounded-md p-1.5 text-xs text-zinc-200"
              >
                <option value="">Baseline Run...</option>
                {runs.slice(0, 25).map((r) => (
                  <option key={r.id} value={r.id}>
                    {r.commitSha.slice(0, 7)} ({r.status})
                  </option>
                ))}
              </select>
              <Button
                type="button"
                size="sm"
                onClick={handleCompare}
                disabled={comparing || !targetRunId || !baselineRunId}
                className="h-8 text-xs"
              >
                {comparing ? <Loader2 className="h-3 w-3 animate-spin mr-1" /> : null}
                Compare
              </Button>
            </div>

            {comparison && (
              <>
                <div className="grid grid-cols-4 gap-2 text-center text-[11px] font-mono">
                  <div className="p-2 rounded bg-rose-950/20 border border-rose-900/50 text-rose-300">
                    <div className="text-sm font-semibold">{grouped.newFailures.length}</div>
                    New Failures
                  </div>
                  <div className="p-2 rounded bg-emerald-950/20 border border-emerald-900/50 text-emerald-300">
                    <div className="text-sm font-semibold">{grouped.newlyFixed.length}</div>
                    Newly Fixed
                  </div>
                  <div className="p-2 rounded bg-amber-950/20 border border-amber-900/50 text-amber-300">
                    <div className="text-sm font-semibold">{grouped.flaky.length}</div>
                    Flaky
                  </div>
                  <div className="p-2 rounded bg-[#141418] border border-[#26262C] text-zinc-300">
                    <div className="text-sm font-semibold">
                      {comparison.failureClusters?.length || 0}
                    </div>
                    Clusters
                  </div>
                </div>

                <Input
                  placeholder="Filter diff by test name, requirement, or error..."
                  value={diffQuery}
                  onChange={(e) => setDiffQuery(e.target.value)}
                  className="h-7 text-xs"
                />

                <div className="space-y-1.5 max-h-60 overflow-y-auto text-xs">
                  {grouped.newFailures.map((entry) => (
                    <div
                      key={`nf-${entry.testCaseId}`}
                      className="p-2 rounded border border-rose-900/40 bg-rose-950/15 space-y-0.5"
                    >
                      <div className="flex items-center justify-between">
                        <span className="font-mono text-rose-200">{entry.testCaseName}</span>
                        <Badge variant="destructive" className="text-[9px]">
                          NEW FAILURE{entry.quarantined ? " · QUARANTINED" : ""}
                        </Badge>
                      </div>
                      {entry.errorMessage && (
                        <div className="text-[11px] text-rose-300/80 truncate">{entry.errorMessage}</div>
                      )}
                    </div>
                  ))}
                  {grouped.newlyFixed.map((entry) => (
                    <div
                      key={`fix-${entry.testCaseId}`}
                      className="p-2 rounded border border-emerald-900/40 bg-emerald-950/15 flex items-center justify-between"
                    >
                      <span className="font-mono text-emerald-200">{entry.testCaseName}</span>
                      <Badge variant="outline" className="text-[9px] text-emerald-300 border-emerald-800">
                        FIXED
                      </Badge>
                    </div>
                  ))}
                  {(comparison.failureClusters ?? []).map((cluster) => (
                    <div
                      key={cluster.failureFingerprint}
                      className="p-2 rounded border border-[#26262C] bg-[#141418] space-y-1"
                    >
                      <div className="flex items-center justify-between text-[11px]">
                        <span className="font-mono text-zinc-400">
                          Fingerprint {cluster.failureFingerprint.slice(0, 12)}...
                        </span>
                        <Badge variant="outline" className="text-[10px]">
                          {cluster.count} test(s)
                        </Badge>
                      </div>
                      {cluster.sampleErrorMessage && (
                        <div className="text-[11px] text-zinc-300 truncate">
                          {cluster.sampleErrorMessage}
                        </div>
                      )}
                    </div>
                  ))}
                </div>
              </>
            )}
          </CardContent>
        </Card>

        {/* Flaky Test Leaderboard & Quarantine */}
        <Card className="border-[#1C1C21] bg-[#0E0E11]">
          <CardHeader className="pb-3">
            <CardTitle className="text-sm flex items-center gap-2 text-zinc-100">
              <AlertTriangle className="h-4 w-4 text-amber-400" />
              Flaky Test Leaderboard &amp; Quarantine ({visibleFlaky.length})
            </CardTitle>
            <CardDescription className="text-xs">
              Quarantined tests stay visible here without blocking release quality gates
            </CardDescription>
          </CardHeader>
          <CardContent className="space-y-3">
            <div className="flex items-center gap-2">
              <Input
                placeholder="Search flaky tests..."
                value={flakySearch}
                onChange={(e) => setFlakySearch(e.target.value)}
                className="h-7 text-xs flex-1"
              />
              <label className="flex items-center gap-1.5 text-[11px] text-zinc-400 cursor-pointer shrink-0">
                <input
                  type="checkbox"
                  checked={hideQuarantined}
                  onChange={(e) => setHideQuarantined(e.target.checked)}
                />
                Hide Quarantined
              </label>
            </div>

            <div className="space-y-2 max-h-72 overflow-y-auto text-xs">
              {loadingFlaky && flakyTests.length === 0 ? (
                <div className="text-zinc-500 text-center py-4">Scanning run history...</div>
              ) : visibleFlaky.length === 0 ? (
                <div className="text-zinc-500 text-center py-6">No flaky tests detected.</div>
              ) : (
                visibleFlaky.map((item) => (
                  <div
                    key={item.testCaseId}
                    className="p-2.5 rounded border border-[#1C1C21] bg-[#141418] flex items-center justify-between gap-2"
                  >
                    <div className="min-w-0 space-y-0.5">
                      <div className="font-mono text-zinc-200 truncate">{item.testCaseName}</div>
                      <div className="text-[10px] text-zinc-400 font-mono">
                        Flip rate: {Number.isFinite(Number(item.flipRate)) ? (Number(item.flipRate) * 100).toFixed(0) : "0"}% ({item.flipCount ?? 0} flips /{" "}
                        {item.totalRunsEvaluated ?? 0} runs)
                      </div>
                      {item.quarantined && item.quarantineReason && (
                        <div className="text-[10px] text-amber-300 truncate">
                          Quarantined: {item.quarantineReason}
                        </div>
                      )}
                    </div>
                    {item.quarantined ? (
                      <Button
                        type="button"
                        size="sm"
                        variant="outline"
                        onClick={() => handleUnquarantine(item)}
                        className="h-7 text-[11px] border-amber-800/60 text-amber-300 shrink-0"
                      >
                        <ShieldCheck className="h-3 w-3 mr-1" /> Unquarantine
                      </Button>
                    ) : (
                      <Button
                        type="button"
                        size="sm"
                        variant="outline"
                        onClick={() => {
                          setQuarantineTarget(item);
                          setQuarantineReason("");
                        }}
                        className="h-7 text-[11px] border-[#26262C] text-zinc-300 shrink-0"
                      >
                        <ShieldAlert className="h-3 w-3 mr-1" /> Quarantine
                      </Button>
                    )}
                  </div>
                ))
              )}
            </div>
          </CardContent>
        </Card>
      </div>

      {/* Quarantine Reason Modal */}
      <Dialog open={!!quarantineTarget} onOpenChange={(open) => !open && setQuarantineTarget(null)}>
        <DialogHeader>
          <div>
            <DialogTitle>Quarantine Flaky Test Case</DialogTitle>
            <DialogDescription>
              {quarantineTarget?.testCaseName} — provide an audit reason to mute gate blocking.
            </DialogDescription>
          </div>
          <DialogClose onClose={() => setQuarantineTarget(null)} />
        </DialogHeader>
        <form onSubmit={handleConfirmQuarantine} className="space-y-3 my-3">
          <Input
            placeholder="Audit reason (e.g. Intermittent Playwright network flake)..."
            value={quarantineReason}
            onChange={(e) => setQuarantineReason(e.target.value)}
            required
          />
          <DialogFooter>
            <Button type="button" variant="outline" size="sm" onClick={() => setQuarantineTarget(null)}>
              Cancel
            </Button>
            <Button type="submit" size="sm" disabled={savingQuarantine}>
              {savingQuarantine ? <Loader2 className="h-3 w-3 animate-spin mr-1" /> : null}
              Confirm Quarantine
            </Button>
          </DialogFooter>
        </form>
      </Dialog>
    </div>
  );
};
