"use client";

import React, { useEffect, useState, useCallback } from "react";
import { GitCommitHorizontal, Plus, CheckCircle2, AlertTriangle, Rocket } from "lucide-react";
import { apiClient, formatUserError } from "@/lib/api-client";
import { Card } from "@/components/ui/card";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";

interface DeploymentItem {
  id: string;
  environment: string;
  versionTag: string;
  commitSha?: string | null;
  status: string;
  startedAt?: string | null;
  finishedAt?: string | null;
  createdAt: string;
}

interface IncidentItem {
  id: string;
  deploymentId?: string | null;
  severity: string;
  title: string;
  detectedAt: string;
  resolvedAt?: string | null;
}

interface Props {
  projectId: string;
  canManage: boolean;
  onDataChanged?: () => void;
}

export const ReleaseTimeline: React.FC<Props> = ({ projectId, canManage, onDataChanged }) => {
  const [deployments, setDeployments] = useState<DeploymentItem[]>([]);
  const [incidents, setIncidents] = useState<IncidentItem[]>([]);
  const [env, setEnv] = useState("PRODUCTION");
  const [versionTag, setVersionTag] = useState("");
  const [commitSha, setCommitSha] = useState("");
  const [depStatus, setDepStatus] = useState("SUCCEEDED");
  const [incTitle, setIncTitle] = useState("");
  const [incSeverity, setIncSeverity] = useState("HIGH");
  const [incDeploymentId, setIncDeploymentId] = useState("");
  const [error, setError] = useState<string | null>(null);

  const loadData = useCallback(async () => {
    if (!projectId) return;
    try {
      const [depRes, incRes] = await Promise.all([
        apiClient.get<DeploymentItem[]>(`/api/v1/projects/${projectId}/deployments`),
        apiClient.get<IncidentItem[]>(`/api/v1/projects/${projectId}/incidents`),
      ]);
      setDeployments(Array.isArray(depRes) ? depRes : []);
      setIncidents(Array.isArray(incRes) ? incRes : []);
    } catch (err) {
      console.warn("Failed to load release timeline data:", err);
      setError(formatUserError(err, "Unable to load deployments and incidents."));
    }
  }, [projectId]);

  useEffect(() => {
    void loadData();
  }, [loadData]);

  const handleCreateDeployment = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!versionTag.trim()) return;
    setError(null);
    try {
      await apiClient.post(`/api/v1/projects/${projectId}/deployments`, {
        environment: env,
        versionTag: versionTag.trim(),
        commitSha: commitSha.trim() || undefined,
        status: depStatus,
      });
      setVersionTag("");
      setCommitSha("");
      await loadData();
      onDataChanged?.();
    } catch (err) {
      setError(formatUserError(err, "Failed to record deployment"));
    }
  };

  const handleUpdateStatus = async (deploymentId: string, status: string) => {
    setError(null);
    try {
      await apiClient.patch(`/api/v1/deployments/${deploymentId}/status`, { status });
      await loadData();
      onDataChanged?.();
    } catch (err) {
      setError(formatUserError(err, "Failed to update deployment status"));
    }
  };

  const handleCreateIncident = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!incTitle.trim()) return;
    setError(null);
    try {
      await apiClient.post(`/api/v1/projects/${projectId}/incidents`, {
        deploymentId: incDeploymentId || undefined,
        severity: incSeverity,
        title: incTitle.trim(),
      });
      setIncTitle("");
      await loadData();
      onDataChanged?.();
    } catch (err) {
      setError(formatUserError(err, "Failed to create incident"));
    }
  };

  const handleResolveIncident = async (incidentId: string) => {
    setError(null);
    try {
      await apiClient.patch(`/api/v1/incidents/${incidentId}/resolve`, {});
      await loadData();
      onDataChanged?.();
    } catch (err) {
      setError(formatUserError(err, "Failed to resolve incident"));
    }
  };

  return (
    <Card className="p-4 border-[#1C1C21] bg-[#0E0E11] space-y-4">
      <div className="flex items-center justify-between border-b border-[#1C1C21] pb-2">
        <div className="flex items-center gap-2">
          <Rocket className="h-4 w-4 text-emerald-400" />
          <h3 className="text-xs font-semibold text-zinc-100 uppercase tracking-wider font-mono">
            Releases, Deployments &amp; Incidents Timeline
          </h3>
        </div>
        <span className="font-mono text-[10px] text-zinc-500">
          {deployments.length} releases · {incidents.length} incidents
        </span>
      </div>

      {error && (
        <div className="rounded border border-rose-500/30 bg-rose-950/20 px-3 py-2 text-xs text-rose-300">
          {error}
        </div>
      )}

      <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
        {/* Deployments Column */}
        <div className="space-y-3">
          {canManage && (
            <form onSubmit={handleCreateDeployment} className="grid grid-cols-2 sm:grid-cols-5 gap-1.5 rounded border border-[#1C1C21] bg-[#141418] p-2.5">
              <select
                aria-label="Deployment environment"
                value={env}
                onChange={(e) => setEnv(e.target.value)}
                className="h-8 rounded border border-[#26262C] bg-[#09090B] px-2 text-[11px] text-zinc-100"
              >
                <option value="PRODUCTION">PRODUCTION</option>
                <option value="STAGING">STAGING</option>
                <option value="DEV">DEV</option>
              </select>
              <Input
                placeholder="Version (v1.0.0)"
                value={versionTag}
                onChange={(e) => setVersionTag(e.target.value)}
                className="h-8 text-xs"
                required
              />
              <Input
                placeholder="Commit SHA"
                value={commitSha}
                onChange={(e) => setCommitSha(e.target.value)}
                className="h-8 text-xs"
              />
              <select
                aria-label="Deployment status"
                value={depStatus}
                onChange={(e) => setDepStatus(e.target.value)}
                className="h-8 rounded border border-[#26262C] bg-[#09090B] px-2 text-[11px] text-zinc-100"
              >
                <option value="SUCCEEDED">SUCCEEDED</option>
                <option value="PENDING">PENDING</option>
                <option value="IN_PROGRESS">IN_PROGRESS</option>
                <option value="FAILED">FAILED</option>
                <option value="ROLLED_BACK">ROLLED_BACK</option>
              </select>
              <Button type="submit" size="sm" className="h-8 text-xs gap-1">
                <Plus className="h-3 w-3" /> Release
              </Button>
            </form>
          )}

          <div className="space-y-1.5 max-h-64 overflow-y-auto">
            {deployments.length === 0 ? (
              <p className="text-xs text-zinc-500 py-4 text-center">No deployments logged for this project.</p>
            ) : (
              deployments.map((d) => (
                <div
                  key={d.id}
                  className="flex items-center justify-between gap-2 rounded border border-[#1C1C21] bg-[#141418] px-3 py-2 text-xs"
                >
                  <div className="min-w-0">
                    <div className="flex items-center gap-2">
                      <span className="font-mono font-semibold text-zinc-100">{d.versionTag}</span>
                      <Badge variant="outline" className="font-mono text-[9px]">{d.environment}</Badge>
                      <Badge
                        variant={
                          d.status === "SUCCEEDED"
                            ? "success"
                            : d.status === "FAILED" || d.status === "ROLLED_BACK"
                            ? "destructive"
                            : "secondary"
                        }
                        className="font-mono text-[9px]"
                      >
                        {d.status}
                      </Badge>
                    </div>
                    <div className="mt-0.5 flex items-center gap-2 font-mono text-[10px] text-zinc-500">
                      {d.commitSha && (
                        <span className="inline-flex items-center gap-1">
                          <GitCommitHorizontal className="h-3 w-3" /> {d.commitSha.slice(0, 7)}
                        </span>
                      )}
                      <span>{new Date(d.createdAt).toLocaleString()}</span>
                    </div>
                  </div>
                  {canManage && d.status !== "ROLLED_BACK" && (
                    <button
                      type="button"
                      onClick={() =>
                        void handleUpdateStatus(d.id, d.status === "SUCCEEDED" ? "ROLLED_BACK" : "SUCCEEDED")
                      }
                      className="rounded border border-[#26262C] px-2 py-1 text-[10px] text-zinc-300 hover:bg-[#1C1C21] cursor-pointer"
                    >
                      {d.status === "SUCCEEDED" ? "Rollback" : "Mark Green"}
                    </button>
                  )}
                </div>
              ))
            )}
          </div>
        </div>

        {/* Incidents Column */}
        <div className="space-y-3">
          {canManage && (
            <form onSubmit={handleCreateIncident} className="grid grid-cols-2 sm:grid-cols-4 gap-1.5 rounded border border-[#1C1C21] bg-[#141418] p-2.5">
              <select
                aria-label="Incident severity"
                value={incSeverity}
                onChange={(e) => setIncSeverity(e.target.value)}
                className="h-8 rounded border border-[#26262C] bg-[#09090B] px-2 text-[11px] text-zinc-100"
              >
                <option value="CRITICAL">CRITICAL</option>
                <option value="HIGH">HIGH</option>
                <option value="MEDIUM">MEDIUM</option>
                <option value="LOW">LOW</option>
              </select>
              <Input
                placeholder="Incident title"
                value={incTitle}
                onChange={(e) => setIncTitle(e.target.value)}
                className="h-8 text-xs sm:col-span-2"
                required
              />
              <select
                aria-label="Linked release"
                value={incDeploymentId}
                onChange={(e) => setIncDeploymentId(e.target.value)}
                className="h-8 rounded border border-[#26262C] bg-[#09090B] px-2 text-[11px] text-zinc-100 hidden"
              >
                <option value="">Release (Optional)</option>
                {deployments.map((d) => (
                  <option key={d.id} value={d.id}>{d.versionTag}</option>
                ))}
              </select>
              <Button type="submit" size="sm" variant="outline" className="h-8 text-xs border-rose-500/30 text-rose-300">
                Log Incident
              </Button>
            </form>
          )}

          <div className="space-y-1.5 max-h-64 overflow-y-auto">
            {incidents.length === 0 ? (
              <p className="text-xs text-zinc-500 py-4 text-center">Zero production incidents recorded.</p>
            ) : (
              incidents.map((inc) => (
                <div
                  key={inc.id}
                  className="flex items-center justify-between gap-2 rounded border border-[#1C1C21] bg-[#141418] px-3 py-2 text-xs"
                >
                  <div className="min-w-0">
                    <div className="flex items-center gap-2">
                      {inc.resolvedAt ? (
                        <CheckCircle2 className="h-3.5 w-3.5 text-emerald-400 shrink-0" />
                      ) : (
                        <AlertTriangle className="h-3.5 w-3.5 text-rose-400 shrink-0" />
                      )}
                      <span className="truncate font-medium text-zinc-100">{inc.title}</span>
                      <Badge variant="outline" className="font-mono text-[9px]">{inc.severity}</Badge>
                    </div>
                    <div className="mt-0.5 font-mono text-[10px] text-zinc-500">
                      Detected: {new Date(inc.detectedAt).toLocaleString()}
                      {inc.resolvedAt ? ` · Resolved: ${new Date(inc.resolvedAt).toLocaleString()}` : " · ACTIVE"}
                    </div>
                  </div>
                  {canManage && !inc.resolvedAt && (
                    <button
                      type="button"
                      onClick={() => void handleResolveIncident(inc.id)}
                      className="rounded border border-emerald-500/30 bg-emerald-950/30 px-2 py-1 text-[10px] text-emerald-300 hover:bg-emerald-900/40 cursor-pointer shrink-0"
                    >
                      Resolve
                    </button>
                  )}
                </div>
              ))
            )}
          </div>
        </div>
      </div>
    </Card>
  );
};
