"use client";

import React, { useState, useEffect, useCallback } from "react";
import {
  CoverageReport,
  QualityGateEvaluation,
  QualityGatePolicy,
  TestRun,
} from "@/types";
import { apiClient, formatUserError } from "@/lib/api-client";
import { evaluateQualityGateDisplay } from "@/lib/testing-qa-helpers";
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
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from "@/components/ui/table";
import { Loader2, Settings2, ShieldAlert, ShieldCheck, BarChart3 } from "lucide-react";

interface Props {
  workspaceId: string;
  runs: TestRun[];
  selectedRun?: TestRun | null;
  onNotify?: (message: string) => void;
}

export const CoverageAndQualityGateCard: React.FC<Props> = ({
  workspaceId,
  runs,
  selectedRun,
  onNotify,
}) => {
  const activeRunId = selectedRun?.id || runs[0]?.id || "";
  const [coverage, setCoverage] = useState<CoverageReport | null>(null);
  const [gateEval, setGateEval] = useState<QualityGateEvaluation | null>(null);
  const [policies, setPolicies] = useState<QualityGatePolicy[]>([]);
  const [loading, setLoading] = useState(false);

  // Policy Editor Modal
  const [showPolicyModal, setShowPolicyModal] = useState(false);
  const [policyName, setPolicyName] = useState("Default Release Gate");
  const [minPassRate, setMinPassRate] = useState("95");
  const [minLineCov, setMinLineCov] = useState("80");
  const [maxCovDrop, setMaxCovDrop] = useState("5");
  const [failOnNewRegressions, setFailOnNewRegressions] = useState(true);
  const [ignoreQuarantinedFlaky, setIgnoreQuarantinedFlaky] = useState(true);
  const [savingPolicy, setSavingPolicy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const loadCoverageAndGate = useCallback(async () => {
    if (!workspaceId) return;
    setLoading(true);
    setError(null);
    try {
      const policyList = await apiClient.listQualityGates<QualityGatePolicy[]>();
      const normalizedPolicies = Array.isArray(policyList) ? policyList : [];
      setPolicies(normalizedPolicies);

      if (normalizedPolicies[0]) {
        const p = normalizedPolicies[0];
        setPolicyName(p.name);
        if (p.minPassRatePct != null) setMinPassRate(String(p.minPassRatePct));
        if (p.minLineCoveragePct != null) setMinLineCov(String(p.minLineCoveragePct));
        if (p.maxCoverageDropPct != null) setMaxCovDrop(String(p.maxCoverageDropPct));
        setFailOnNewRegressions(p.failOnNewRegressions);
        setIgnoreQuarantinedFlaky(p.ignoreQuarantinedFlaky);
      }

      if (!activeRunId) {
        setCoverage(null);
        setGateEval(null);
        return;
      }

      const [covRes, gateRes] = await Promise.allSettled([
        apiClient.getRunCoverage<CoverageReport>(activeRunId),
        apiClient.evaluateRunQualityGate<QualityGateEvaluation>(activeRunId),
      ]);

      setCoverage(covRes.status === "fulfilled" ? covRes.value : null);
      setGateEval(gateRes.status === "fulfilled" ? gateRes.value : null);
    } catch (err) {
      setError(formatUserError(err, "Failed to evaluate coverage and quality gate."));
    } finally {
      setLoading(false);
    }
  }, [workspaceId, activeRunId]);

  useEffect(() => {
    loadCoverageAndGate();
  }, [loadCoverageAndGate]);

  const handleSavePolicy = async (e: React.FormEvent) => {
    e.preventDefault();
    setSavingPolicy(true);
    setError(null);
    try {
      const payload = {
        name: policyName.trim() || "Default Release Gate",
        minPassRatePct: minPassRate ? Number(minPassRate) : null,
        minLineCoveragePct: minLineCov ? Number(minLineCov) : null,
        maxCoverageDropPct: maxCovDrop ? Number(maxCovDrop) : null,
        failOnNewRegressions,
        ignoreQuarantinedFlaky,
        active: true,
      };
      if (policies[0]) {
        await apiClient.updateQualityGate(policies[0].id, payload);
      } else {
        await apiClient.createQualityGate(payload);
      }
      setShowPolicyModal(false);
      await loadCoverageAndGate();
      onNotify?.("Saved quality gate policy.");
    } catch (err) {
      setError(formatUserError(err, "Failed to update quality gate policy."));
    } finally {
      setSavingPolicy(false);
    }
  };

  const gateDisplay = evaluateQualityGateDisplay(gateEval);

  return (
    <div className="space-y-4">
      {error && (
        <div className="rounded-md border border-rose-900/60 bg-rose-950/20 p-3 text-xs text-rose-300">
          {error}
        </div>
      )}

      <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
        {/* Quality Gate Card */}
        <Card className="border-[#1C1C21] bg-[#0E0E11]">
          <CardHeader className="pb-3 flex flex-row items-center justify-between">
            <div>
              <CardTitle className="text-sm flex items-center gap-2 text-zinc-100">
                {gateDisplay.badgeVariant === "success" ? (
                  <ShieldCheck className="h-4 w-4 text-emerald-400" />
                ) : (
                  <ShieldAlert className="h-4 w-4 text-rose-400" />
                )}
                Quality Gate Status
              </CardTitle>
              <CardDescription className="text-xs">
                {activeRunId ? `Evaluating Run ${activeRunId.slice(0, 8)}` : "No test run selected"}
              </CardDescription>
            </div>
            <Button
              type="button"
              size="sm"
              variant="outline"
              onClick={() => setShowPolicyModal(true)}
              className="h-7 text-xs gap-1 border-[#26262C]"
            >
              <Settings2 className="h-3 w-3" /> Edit Policy
            </Button>
          </CardHeader>
          <CardContent className="space-y-3 text-xs">
            <div className="flex items-center justify-between p-3 rounded border border-[#1C1C21] bg-[#141418]">
              <div className="space-y-1">
                <div className="font-medium text-zinc-200">{gateDisplay.headline}</div>
                <div className="text-[11px] text-zinc-400 font-mono">
                  Effective Pass: {gateDisplay.effectivePassRateLabel} · Raw Pass:{" "}
                  {gateDisplay.rawPassRateLabel}
                  {gateDisplay.quarantinedIgnoredCount > 0
                    ? ` · ${gateDisplay.quarantinedIgnoredCount} quarantined ignored`
                    : ""}
                </div>
              </div>
              <Badge
                variant={gateDisplay.badgeVariant === "destructive" ? "destructive" : "outline"}
                className={
                  gateDisplay.badgeVariant === "success"
                    ? "text-emerald-300 border-emerald-800 bg-emerald-950/30 font-mono"
                    : "font-mono"
                }
              >
                {loading ? "..." : gateDisplay.statusLabel}
              </Badge>
            </div>

            {gateEval?.violations && gateEval.violations.length > 0 && (
              <div className="space-y-1.5">
                <div className="text-[11px] font-semibold text-rose-300">Rule Violations</div>
                {gateEval.violations.map((v, idx) => (
                  <div
                    key={`${v.rule}-${idx}`}
                    className="p-2 rounded border border-rose-900/50 bg-rose-950/20 text-rose-200 flex items-center justify-between gap-2"
                  >
                    <span>{v.message}</span>
                    <span className="font-mono text-[10px] shrink-0">
                      {v.actualValue} / {v.thresholdValue}
                    </span>
                  </div>
                ))}
              </div>
            )}
          </CardContent>
        </Card>

        {/* Code Coverage Meters & File Breakdown */}
        <Card className="border-[#1C1C21] bg-[#0E0E11]">
          <CardHeader className="pb-3">
            <CardTitle className="text-sm flex items-center gap-2 text-zinc-100">
              <BarChart3 className="h-4 w-4 text-zinc-400" />
              Code Coverage Summary {coverage ? `(${coverage.format})` : ""}
            </CardTitle>
            <CardDescription className="text-xs">
              Line, branch, method percentages and per-file coverage breakdown
            </CardDescription>
          </CardHeader>
          <CardContent className="space-y-3 text-xs">
            {!coverage ? (
              <div className="py-6 text-center text-zinc-500 border border-dashed border-[#26262C] rounded">
                No coverage report attached to this run yet. Upload JaCoCo, Cobertura, or LCOV via Multi-Format Upload.
              </div>
            ) : (
              <>
                <div className="grid grid-cols-3 gap-2">
                  {[
                    { label: "Line", value: coverage.lineCoveragePct },
                    { label: "Branch", value: coverage.branchCoveragePct },
                    { label: "Method", value: coverage.methodCoveragePct },
                  ].map((m) => (
                    <div key={m.label} className="p-2.5 rounded border border-[#1C1C21] bg-[#141418] space-y-1">
                      <div className="flex justify-between text-[11px] text-zinc-400">
                        <span>{m.label}</span>
                        <span className="font-mono text-zinc-100 font-semibold">
                          {Number(m.value ?? 0).toFixed(1)}%
                        </span>
                      </div>
                      <div className="h-1.5 w-full rounded bg-zinc-800 overflow-hidden">
                        <div
                          className="h-full bg-emerald-500"
                          style={{ width: `${Math.min(100, Math.max(0, Number(m.value ?? 0)))}%` }}
                        />
                      </div>
                    </div>
                  ))}
                </div>

                {coverage.fileBreakdown && coverage.fileBreakdown.length > 0 && (
                  <div className="max-h-48 overflow-y-auto border border-[#1C1C21] rounded">
                    <Table>
                      <TableHeader className="bg-[#141418]">
                        <TableRow className="border-[#1C1C21]">
                          <TableHead className="text-[11px]">File</TableHead>
                          <TableHead className="text-[11px]">Lines</TableHead>
                          <TableHead className="text-[11px] text-right">Line %</TableHead>
                        </TableRow>
                      </TableHeader>
                      <TableBody>
                        {coverage.fileBreakdown.slice(0, 30).map((f) => (
                          <TableRow key={f.filePath} className="border-[#1C1C21]">
                            <TableCell className="font-mono text-[11px] text-zinc-300 truncate max-w-[220px]">
                              {f.filePath}
                            </TableCell>
                            <TableCell className="font-mono text-[11px] text-zinc-400">
                              {f.linesCovered}/{f.linesTotal}
                            </TableCell>
                            <TableCell className="font-mono text-[11px] text-right text-emerald-300">
                              {Number(f.lineCoveragePct ?? 0).toFixed(1)}%
                            </TableCell>
                          </TableRow>
                        ))}
                      </TableBody>
                    </Table>
                  </div>
                )}
              </>
            )}
          </CardContent>
        </Card>
      </div>

      {/* Policy Modal */}
      <Dialog open={showPolicyModal} onOpenChange={setShowPolicyModal}>
        <DialogHeader>
          <div>
            <DialogTitle>Quality Gate Policy Configuration</DialogTitle>
            <DialogDescription>
              Configure release thresholds and quarantine exemptions for this workspace.
            </DialogDescription>
          </div>
          <DialogClose onClose={() => setShowPolicyModal(false)} />
        </DialogHeader>
        <form onSubmit={handleSavePolicy} className="space-y-3 my-3 text-xs">
          <div className="space-y-1">
            <label className="font-medium text-zinc-300">Policy Name</label>
            <Input value={policyName} onChange={(e) => setPolicyName(e.target.value)} required />
          </div>
          <div className="grid grid-cols-3 gap-2">
            <div className="space-y-1">
              <label className="text-zinc-400">Min Pass Rate (%)</label>
              <Input type="number" step="0.1" value={minPassRate} onChange={(e) => setMinPassRate(e.target.value)} />
            </div>
            <div className="space-y-1">
              <label className="text-zinc-400">Min Line Coverage (%)</label>
              <Input type="number" step="0.1" value={minLineCov} onChange={(e) => setMinLineCov(e.target.value)} />
            </div>
            <div className="space-y-1">
              <label className="text-zinc-400">Max Cov Drop (%)</label>
              <Input type="number" step="0.1" value={maxCovDrop} onChange={(e) => setMaxCovDrop(e.target.value)} />
            </div>
          </div>
          <div className="flex flex-col gap-2 pt-1">
            <label className="flex items-center gap-2 text-zinc-300 cursor-pointer">
              <input
                type="checkbox"
                checked={failOnNewRegressions}
                onChange={(e) => setFailOnNewRegressions(e.target.checked)}
              />
              Fail gate on new regressions vs baseline run
            </label>
            <label className="flex items-center gap-2 text-zinc-300 cursor-pointer">
              <input
                type="checkbox"
                checked={ignoreQuarantinedFlaky}
                onChange={(e) => setIgnoreQuarantinedFlaky(e.target.checked)}
              />
              Exclude quarantined flaky test failures from blocking gate
            </label>
          </div>
          <DialogFooter>
            <Button type="button" variant="outline" size="sm" onClick={() => setShowPolicyModal(false)}>
              Cancel
            </Button>
            <Button type="submit" size="sm" disabled={savingPolicy}>
              {savingPolicy ? <Loader2 className="h-3 w-3 animate-spin mr-1" /> : null}
              Save Policy
            </Button>
          </DialogFooter>
        </form>
      </Dialog>
    </div>
  );
};
