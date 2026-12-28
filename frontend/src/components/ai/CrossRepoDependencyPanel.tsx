"use client";

import React, { useCallback, useEffect, useState } from "react";
import { apiClient, formatUserError } from "@/lib/api-client";
import {
  AiDistributedImpactResponse,
  AiRepositoryDependencyRecord,
  Repository,
} from "@/types";
import { AlertCircle, ArrowRight, GitBranch, Loader2, Network, Plus, RefreshCw } from "lucide-react";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";

interface CrossRepoDependencyPanelProps {
  selectedRepoId: string;
  repositories: Repository[];
  selectedPrNumber?: number | "";
  commitSha?: string;
}

export function CrossRepoDependencyPanel({
  selectedRepoId,
  repositories,
  selectedPrNumber,
  commitSha,
}: CrossRepoDependencyPanelProps) {
  const [roleFilter, setRoleFilter] = useState<"both" | "source" | "target">("both");
  const [stateFilter, setStateFilter] = useState<"ACTIVE" | "STALE">("ACTIVE");
  const [dependencies, setDependencies] = useState<AiRepositoryDependencyRecord[]>([]);
  const [isLoadingDeps, setIsLoadingDeps] = useState(false);

  const [targetRepoId, setTargetRepoId] = useState("");
  const [depType, setDepType] = useState("HTTP_API");
  const [confidence, setConfidence] = useState("HIGH");
  const [evidenceFilePath, setEvidenceFilePath] = useState("");
  const [isSubmittingDep, setIsSubmittingDep] = useState(false);

  const [impact, setImpact] = useState<AiDistributedImpactResponse | null>(null);
  const [isLoadingImpact, setIsLoadingImpact] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  const loadRepoDeps = useCallback(async () => {
    if (!selectedRepoId) return;
    setIsLoadingDeps(true);
    setError(null);
    try {
      const list = await apiClient.listAiRepositoryDependencies<AiRepositoryDependencyRecord[]>(
        selectedRepoId,
        { role: roleFilter, state: stateFilter }
      );
      setDependencies(Array.isArray(list) ? list : []);
    } catch (err) {
      setError(formatUserError(err, "Failed to load repository dependencies."));
    } finally {
      setIsLoadingDeps(false);
    }
  }, [selectedRepoId, roleFilter, stateFilter]);

  useEffect(() => {
    void loadRepoDeps();
  }, [loadRepoDeps]);

  const handleRegisterDep = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!selectedRepoId || !targetRepoId) return;
    setIsSubmittingDep(true);
    setError(null);
    setNotice(null);
    try {
      await apiClient.registerAiRepositoryDependency(selectedRepoId, {
        source_repository_id: selectedRepoId,
        target_repository_id: targetRepoId,
        dependency_type: depType,
        confidence,
        evidence_file_path: evidenceFilePath.trim() || undefined,
        commit_sha: commitSha || undefined,
      });
      setEvidenceFilePath("");
      setNotice("Registered cross-repository dependency edge.");
      await loadRepoDeps();
    } catch (err) {
      setError(formatUserError(err, "Failed to register dependency edge."));
    } finally {
      setIsSubmittingDep(false);
    }
  };

  const handleEvaluateDistributedImpact = async () => {
    if (!selectedRepoId) return;
    setIsLoadingImpact(true);
    setError(null);
    try {
      const res = await apiClient.getAiDistributedImpact<AiDistributedImpactResponse>(selectedRepoId, {
        pr_number: typeof selectedPrNumber === "number" ? selectedPrNumber : undefined,
        commit_sha: commitSha || undefined,
      });
      setImpact(res);
    } catch (err) {
      setError(formatUserError(err, "Failed to evaluate distributed impact."));
    } finally {
      setIsLoadingImpact(false);
    }
  };

  if (!selectedRepoId) return null;

  const repoNameMap = Object.fromEntries(repositories.map((r) => [r.id, r.fullName || r.name]));

  return (
    <div className="space-y-4">
      {error && (
        <div className="flex items-center gap-2 rounded border border-rose-900/60 bg-rose-950/20 p-2.5 text-xs text-rose-300">
          <AlertCircle className="h-4 w-4 shrink-0 text-rose-400" />
          <span>{error}</span>
        </div>
      )}

      {notice && (
        <div className="rounded border border-emerald-900/60 bg-emerald-950/20 p-2.5 text-xs text-emerald-300">
          {notice}
        </div>
      )}

      <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
        {/* Per-Repo Dependencies + Manual Registration */}
        <Card className="border-[#1C1C21] bg-[#0E0E11]">
          <CardHeader className="pb-3">
            <div className="flex items-center justify-between gap-2">
              <div>
                <CardTitle className="text-xs font-semibold uppercase tracking-wider text-zinc-200 flex items-center gap-2">
                  <GitBranch className="h-4 w-4 text-zinc-400" />
                  Selected Repository Edges
                </CardTitle>
                <CardDescription className="text-xs text-zinc-400 mt-0.5">
                  Scoped dependency links for {repoNameMap[selectedRepoId] || selectedRepoId.slice(0, 8)}.
                </CardDescription>
              </div>
              <Button
                variant="outline"
                size="sm"
                onClick={() => void loadRepoDeps()}
                disabled={isLoadingDeps}
                className="h-7 text-xs border-[#26262C]"
              >
                <RefreshCw className={`h-3 w-3 ${isLoadingDeps ? "animate-spin" : ""}`} />
              </Button>
            </div>
          </CardHeader>

          <CardContent className="space-y-3 pt-0">
            <div className="flex items-center gap-2 text-xs">
              <select
                aria-label="Dependency Role Filter"
                value={roleFilter}
                onChange={(e) => setRoleFilter(e.target.value as "both" | "source" | "target")}
                className="h-7 rounded border border-[#26262C] bg-[#09090B] px-2 text-xs text-zinc-200"
              >
                <option value="both">Role: Both</option>
                <option value="source">Upstream (depends on)</option>
                <option value="target">Downstream (dependents)</option>
              </select>
              <select
                aria-label="Dependency State Filter"
                value={stateFilter}
                onChange={(e) => setStateFilter(e.target.value as "ACTIVE" | "STALE")}
                className="h-7 rounded border border-[#26262C] bg-[#09090B] px-2 text-xs text-zinc-200"
              >
                <option value="ACTIVE">ACTIVE</option>
                <option value="STALE">STALE</option>
              </select>
            </div>

            <form onSubmit={handleRegisterDep} className="space-y-2 rounded border border-[#1C1C21] bg-[#09090B] p-3">
              <div className="text-[11px] font-semibold text-zinc-300 flex items-center gap-1.5">
                <Plus className="h-3 w-3" />
                Register Authoritative Dependency Edge
              </div>
              <div className="grid grid-cols-1 sm:grid-cols-2 gap-2">
                <select
                  aria-label="Target Repository"
                  value={targetRepoId}
                  onChange={(e) => setTargetRepoId(e.target.value)}
                  className="h-7 rounded border border-[#26262C] bg-[#141418] px-2 text-xs text-zinc-200"
                  required
                >
                  <option value="">Select target repo...</option>
                  {repositories.map((r) => (
                    <option key={r.id} value={r.id}>
                      {r.fullName || r.name}
                    </option>
                  ))}
                </select>
                <select
                  aria-label="Dependency Type"
                  value={depType}
                  onChange={(e) => setDepType(e.target.value)}
                  className="h-7 rounded border border-[#26262C] bg-[#141418] px-2 text-xs text-zinc-200"
                >
                  <option value="HTTP_API">HTTP_API</option>
                  <option value="GRPC">GRPC</option>
                  <option value="EVENT_CONTRACT">EVENT_CONTRACT</option>
                  <option value="SHARED_LIBRARY">SHARED_LIBRARY</option>
                </select>
              </div>
              <div className="grid grid-cols-1 sm:grid-cols-3 gap-2">
                <Input
                  placeholder="Evidence path (optional)"
                  value={evidenceFilePath}
                  onChange={(e) => setEvidenceFilePath(e.target.value)}
                  className="sm:col-span-2 h-7 text-xs font-mono"
                />
                <Button
                  type="submit"
                  size="sm"
                  disabled={isSubmittingDep || !targetRepoId}
                  className="h-7 text-xs bg-zinc-100 hover:bg-zinc-200 text-zinc-900"
                >
                  {isSubmittingDep ? "Saving..." : "Register"}
                </Button>
              </div>
            </form>

            {dependencies.length === 0 ? (
              <div className="text-[11px] text-zinc-500 py-2">
                No {stateFilter.toLowerCase()} dependencies matching role filter `{roleFilter}`.
              </div>
            ) : (
              <div className="space-y-1.5 max-h-48 overflow-y-auto">
                {dependencies.map((d) => (
                  <div
                    key={d.id}
                    className="p-2 rounded border border-[#1C1C21] bg-[#09090B] flex items-center justify-between gap-2 text-[11px]"
                  >
                    <div className="flex items-center gap-1.5 min-w-0 font-mono text-zinc-200">
                      <span className="truncate">{repoNameMap[d.source_repository_id] || d.source_repository_id.slice(0, 8)}</span>
                      <ArrowRight className="h-3 w-3 text-zinc-500 shrink-0" />
                      <span className="truncate">{repoNameMap[d.target_repository_id] || d.target_repository_id.slice(0, 8)}</span>
                    </div>
                    <Badge variant="outline" className="text-[9px] font-mono border-[#26262C] shrink-0">
                      {d.dependency_type}
                    </Badge>
                  </div>
                ))}
              </div>
            )}
          </CardContent>
        </Card>

        {/* Distributed Change Impact Evaluation */}
        <Card className="border-[#1C1C21] bg-[#0E0E11]">
          <CardHeader className="pb-3">
            <div className="flex items-center justify-between gap-2">
              <div>
                <CardTitle className="text-xs font-semibold uppercase tracking-wider text-zinc-200 flex items-center gap-2">
                  <Network className="h-4 w-4 text-zinc-400" />
                  Distributed Blast Radius
                </CardTitle>
                <CardDescription className="text-xs text-zinc-400 mt-0.5">
                  Evaluate downstream compatibility and CI health for this repository{selectedPrNumber ? ` PR #${selectedPrNumber}` : ""}.
                </CardDescription>
              </div>
              <Button
                size="sm"
                onClick={() => void handleEvaluateDistributedImpact()}
                disabled={isLoadingImpact}
                className="h-7 text-xs gap-1.5 bg-zinc-100 hover:bg-zinc-200 text-zinc-900 font-medium"
              >
                {isLoadingImpact ? <Loader2 className="h-3 w-3 animate-spin" /> : <Network className="h-3 w-3" />}
                Evaluate Impact
              </Button>
            </div>
          </CardHeader>

          <CardContent className="space-y-3 pt-0">
            {impact ? (
              <div className="space-y-3 text-xs">
                <div className="grid grid-cols-3 gap-2">
                  <div className="p-2.5 rounded border border-[#1C1C21] bg-[#09090B]">
                    <div className="text-[10px] text-zinc-400">Distributed Risk</div>
                    <div className="font-mono font-semibold text-zinc-100 mt-0.5">
                      {impact.distributed_risk_level || "UNKNOWN"} ({Number.isFinite(Number(impact.distributed_risk_score)) ? Number(impact.distributed_risk_score).toFixed(1) : "0.0"})
                    </div>
                  </div>
                  <div className="p-2.5 rounded border border-[#1C1C21] bg-[#09090B]">
                    <div className="text-[10px] text-zinc-500">Contract Status</div>
                    <div className="font-mono font-semibold text-amber-300 mt-0.5 truncate">
                      {impact.contract_status}
                    </div>
                  </div>
                  <div className="p-2.5 rounded border border-[#1C1C21] bg-[#09090B]">
                    <div className="text-[10px] text-zinc-500">Downstream Reach</div>
                    <div className="font-mono font-semibold text-zinc-100 mt-0.5">
                      {impact.direct_downstream_count} direct / {impact.transitive_downstream_count} total
                    </div>
                  </div>
                </div>

                {impact.contract_rationale && (
                  <p className="text-[11px] text-zinc-400 bg-[#09090B] p-2.5 rounded border border-[#1C1C21]">
                    {impact.contract_rationale}
                  </p>
                )}

                {impact.downstream_impacts.length > 0 && (
                  <div className="space-y-1.5 max-h-48 overflow-y-auto">
                    {impact.downstream_impacts.map((imp) => (
                      <div
                        key={imp.repository_id}
                        className="p-2 rounded border border-[#1C1C21] bg-[#09090B] flex items-center justify-between gap-2 text-[11px]"
                      >
                        <div>
                          <div className="font-mono text-zinc-200">{imp.repository_name}</div>
                          <div className="text-[10px] text-zinc-500 font-mono">
                            {imp.dependency_type} · depth {imp.depth} · contract {imp.contract_status}
                          </div>
                        </div>
                        <Badge variant="outline" className="text-[9px] font-mono border-[#26262C]">
                          CI: {imp.ci_conclusion || imp.ci_status || "UNKNOWN"}
                        </Badge>
                      </div>
                    ))}
                  </div>
                )}
              </div>
            ) : (
              <div className="text-xs text-zinc-500 py-8 text-center border border-dashed border-[#26262C] rounded-md">
                Click &ldquo;Evaluate Impact&rdquo; to compute downstream repository risk &amp; contract compatibility.
              </div>
            )}
          </CardContent>
        </Card>
      </div>
    </div>
  );
}
