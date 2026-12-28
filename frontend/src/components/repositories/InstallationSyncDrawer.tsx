"use client";

import React, { useCallback, useEffect, useState } from "react";
import { apiClient, formatUserError } from "@/lib/api-client";
import { GitHubInstallation, InstallationDiscovery, ReconciliationReport } from "@/types";
import {
  AlertCircle,
  CheckCircle2,
  ExternalLink,
  GitBranch,
  Loader2,
  RefreshCw,
  ShieldCheck,
  Sparkles,
  X,
} from "lucide-react";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";

interface InstallationSyncDrawerProps {
  open: boolean;
  workspaceId: string;
  onClose: () => void;
  onUpdated: () => Promise<void> | void;
}

export function InstallationSyncDrawer({
  open,
  workspaceId,
  onClose,
  onUpdated,
}: InstallationSyncDrawerProps) {
  const [currentInstall, setCurrentInstall] = useState<GitHubInstallation | null>(null);
  const [discovery, setDiscovery] = useState<InstallationDiscovery | null>(null);
  const [reconciliation, setReconciliation] = useState<ReconciliationReport | null>(null);
  const [isLoading, setIsLoading] = useState(false);
  const [busyAction, setBusyAction] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  const loadSeqRef = React.useRef(0);

  const loadState = useCallback(async () => {
    if (!open || !workspaceId) return;
    const seq = ++loadSeqRef.current;
    setIsLoading(true);
    setError(null);
    const [curRes, discRes] = await Promise.allSettled([
      apiClient.getCurrentInstallation<GitHubInstallation>(workspaceId),
      apiClient.discoverInstallations<InstallationDiscovery>(workspaceId),
    ]);

    if (seq !== loadSeqRef.current) return;

    const resolvedCurrent = curRes.status === "fulfilled" ? curRes.value : null;
    if (curRes.status === "rejected") {
      console.warn("Could not fetch current GitHub installation:", curRes.reason);
    }

    if (discRes.status === "fulfilled") {
      setDiscovery(discRes.value);
      setCurrentInstall(resolvedCurrent || discRes.value?.currentInstallation || null);
    } else {
      setCurrentInstall(resolvedCurrent);
      setError(formatUserError(discRes.reason, "Could not query GitHub installations."));
    }
    setIsLoading(false);
  }, [open, workspaceId]);

  useEffect(() => {
    if (!open) return;
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === "Escape") onClose();
    };
    const prevOverflow = document.body.style.overflow;
    document.body.style.overflow = "hidden";
    document.addEventListener("keydown", onKeyDown);
    return () => {
      document.body.style.overflow = prevOverflow;
      document.removeEventListener("keydown", onKeyDown);
    };
  }, [open, onClose]);

  useEffect(() => {
    if (open) {
      setReconciliation(null);
      setNotice(null);
      void loadState();
    }
  }, [open, loadState]);

  const handleClaim = async (installationId: number) => {
    setBusyAction(`claim-${installationId}`);
    setError(null);
    setNotice(null);
    try {
      await apiClient.claimInstallation({ installationId, workspaceId });
      setNotice(`Claimed installation #${installationId} for workspace.`);
      await loadState();
      await onUpdated();
    } catch (err) {
      setError(formatUserError(err, "Failed to claim GitHub installation."));
    } finally {
      setBusyAction(null);
    }
  };

  const handleAutoOnboard = async (installationId?: number) => {
    setBusyAction(installationId ? `onboard-${installationId}` : "onboard-auto");
    setError(null);
    setNotice(null);
    try {
      await apiClient.autoOnboardInstallation({ installationId, workspaceId });
      setNotice("Auto-onboarded installation and imported accessible repositories.");
      await loadState();
      await onUpdated();
    } catch (err) {
      setError(formatUserError(err, "Auto-onboard failed."));
    } finally {
      setBusyAction(null);
    }
  };

  const handleReconcile = async (installationId: number) => {
    setBusyAction(`reconcile-${installationId}`);
    setError(null);
    setNotice(null);
    try {
      const report = await apiClient.reconcileInstallation<ReconciliationReport>(
        installationId,
        workspaceId
      );
      setReconciliation(report);
      setNotice(
        `Reconciled #${installationId}: ${report.totalAccessible} accessible, +${report.newlyAdded} added, ${report.removedOrInaccessible} removed.`
      );
      await loadState();
      await onUpdated();
    } catch (err) {
      setError(formatUserError(err, "Failed to reconcile installation."));
    } finally {
      setBusyAction(null);
    }
  };

  if (!open) return null;

  return (
    <div
      className="fixed inset-0 z-50 flex justify-end"
      role="dialog"
      aria-modal="true"
      aria-label="GitHub App Installation and Sync"
    >
      <div
        aria-hidden="true"
        className="fixed inset-0 bg-black/75 backdrop-blur-xs"
        onClick={onClose}
      />
      <div className="relative z-10 w-full max-w-xl bg-[#0E0E11] border-l border-[#26262C] h-full flex flex-col shadow-2xl">
        <div className="flex items-center justify-between px-5 py-4 border-b border-[#1C1C21]">
          <div className="flex items-center gap-2">
            <ShieldCheck className="h-4 w-4 text-zinc-300" />
            <div>
              <h2 className="text-sm font-semibold text-zinc-100">GitHub App Installation &amp; Sync</h2>
              <p className="text-[11px] text-zinc-400">
                Discover, claim, auto-onboard, or reconcile workspace GitHub installations.
              </p>
            </div>
          </div>
          <button
            type="button"
            onClick={onClose}
            className="text-zinc-400 hover:text-zinc-100 p-1 rounded"
            aria-label="Close drawer"
          >
            <X className="h-4 w-4" />
          </button>
        </div>

        <div className="flex-1 overflow-y-auto p-5 space-y-4">
          <div className="flex items-center justify-between">
            <Button
              variant="outline"
              size="sm"
              onClick={() => void loadState()}
              disabled={isLoading}
              className="h-7 text-xs gap-1.5 border-[#26262C]"
            >
              <RefreshCw className={`h-3 w-3 ${isLoading ? "animate-spin" : ""}`} />
              Discover Installations
            </Button>

            <Button
              size="sm"
              onClick={() => void handleAutoOnboard()}
              disabled={busyAction !== null}
              className="h-7 text-xs gap-1.5 bg-zinc-100 hover:bg-zinc-200 text-zinc-900 font-medium"
            >
              <Sparkles className="h-3 w-3" />
              {busyAction === "onboard-auto" ? "Onboarding..." : "Auto-Onboard Workspace"}
            </Button>
          </div>

          {notice && (
            <div className="flex items-center gap-2 rounded border border-emerald-900/60 bg-emerald-950/20 p-2.5 text-xs text-emerald-300">
              <CheckCircle2 className="h-4 w-4 shrink-0 text-emerald-400" />
              <span>{notice}</span>
            </div>
          )}

          {error && (
            <div className="flex items-center gap-2 rounded border border-rose-900/60 bg-rose-950/20 p-2.5 text-xs text-rose-300">
              <AlertCircle className="h-4 w-4 shrink-0 text-rose-400" />
              <span>{error}</span>
            </div>
          )}

          {/* Active Installation */}
          <div className="rounded-lg border border-[#1C1C21] bg-[#09090B] p-4 space-y-3">
            <div className="flex items-center justify-between">
              <span className="text-xs font-semibold text-zinc-200">Current Workspace Installation</span>
              {currentInstall ? (
                <Badge variant="outline" className="text-[10px] font-mono border-emerald-900/60 text-emerald-300">
                  {currentInstall.status}
                </Badge>
              ) : (
                <Badge variant="outline" className="text-[10px] font-mono border-[#26262C] text-zinc-400">
                  NONE
                </Badge>
              )}
            </div>

            {currentInstall ? (
              <div className="space-y-2.5 text-xs">
                <div className="grid grid-cols-2 gap-2 text-[11px] font-mono text-zinc-300">
                  <div>
                    Account: <strong className="text-zinc-100">{currentInstall.accountLogin}</strong>
                  </div>
                  <div>
                    ID: <strong className="text-zinc-100">#{currentInstall.installationId}</strong>
                  </div>
                  <div>Type: {currentInstall.accountType}</div>
                  <div>Scope: {currentInstall.scope || "WORKSPACE"}</div>
                </div>
                <div className="flex items-center gap-2">
                  <Button
                    variant="outline"
                    size="sm"
                    onClick={() => void handleReconcile(currentInstall.installationId)}
                    disabled={busyAction !== null}
                    className="h-7 text-xs gap-1.5 border-[#26262C]"
                  >
                    <RefreshCw
                      className={`h-3 w-3 ${
                        busyAction === `reconcile-${currentInstall.installationId}` ? "animate-spin" : ""
                      }`}
                    />
                    Reconcile Installation
                  </Button>
                  <a
                    href={`https://github.com/settings/installations/${currentInstall.installationId}`}
                    target="_blank"
                    rel="noopener noreferrer"
                    className="text-[11px] text-zinc-400 hover:text-zinc-100 flex items-center gap-1"
                  >
                    Configure on GitHub
                    <ExternalLink className="h-3 w-3" />
                  </a>
                </div>
              </div>
            ) : (
              <p className="text-xs text-zinc-500">
                No GitHub App installation claimed for this workspace yet. Claim one below or install the GitHub App.
              </p>
            )}
          </div>

          {reconciliation && (
            <div className="rounded-lg border border-sky-900/50 bg-sky-950/15 p-3.5 space-y-1.5 text-xs">
              <div className="font-semibold text-sky-300">
                Reconciliation Summary (@{reconciliation.accountLogin})
              </div>
              <div className="grid grid-cols-3 gap-2 font-mono text-[11px] text-zinc-300">
                <div>Accessible: {reconciliation.totalAccessible}</div>
                <div className="text-emerald-300">Added: +{reconciliation.newlyAdded}</div>
                <div className="text-amber-300">Removed: {reconciliation.removedOrInaccessible}</div>
              </div>
            </div>
          )}

          {/* Discovery Candidates */}
          <div className="rounded-lg border border-[#1C1C21] bg-[#09090B] p-4 space-y-3">
            <div className="flex items-center justify-between">
              <span className="text-xs font-semibold text-zinc-200 flex items-center gap-1.5">
                <GitBranch className="h-3.5 w-3.5 text-zinc-400" />
                Discovered Installation Candidates
              </span>
              {discovery?.appInstallUrl && (
                <a
                  href={discovery.appInstallUrl}
                  target="_blank"
                  rel="noopener noreferrer"
                  className="text-[11px] text-zinc-300 hover:text-white underline flex items-center gap-1"
                >
                  Install GitHub App
                  <ExternalLink className="h-3 w-3" />
                </a>
              )}
            </div>

            {isLoading ? (
              <div className="flex items-center gap-2 text-xs text-zinc-400 py-4 justify-center">
                <Loader2 className="h-4 w-4 animate-spin" />
                Discovering GitHub installations...
              </div>
            ) : discovery && discovery.candidates.length > 0 ? (
              <div className="space-y-2">
                {discovery.candidates.map((cand) => (
                  <div
                    key={cand.installationId}
                    className="p-3 rounded border border-[#1C1C21] bg-[#0E0E11] flex flex-col sm:flex-row sm:items-center justify-between gap-2 text-xs"
                  >
                    <div>
                      <div className="flex items-center gap-2">
                        <span className="font-semibold text-zinc-100">{cand.accountLogin}</span>
                        <Badge variant="outline" className="text-[9px] font-mono border-[#26262C] text-zinc-400">
                          #{cand.installationId}
                        </Badge>
                        <Badge variant="outline" className="text-[9px] font-mono border-[#26262C] text-zinc-400">
                          {cand.status}
                        </Badge>
                      </div>
                      <div className="text-[11px] text-zinc-500 font-mono mt-0.5">
                        {cand.accountType} · {cand.repositorySelection} repos
                      </div>
                    </div>

                    <div className="flex items-center gap-1.5">
                      <Button
                        variant="outline"
                        size="sm"
                        disabled={busyAction !== null}
                        onClick={() => void handleClaim(cand.installationId)}
                        className="h-7 text-[11px] border-[#26262C]"
                      >
                        {busyAction === `claim-${cand.installationId}` ? "Claiming..." : "Claim"}
                      </Button>
                      <Button
                        size="sm"
                        disabled={busyAction !== null}
                        onClick={() => void handleAutoOnboard(cand.installationId)}
                        className="h-7 text-[11px] bg-zinc-100 hover:bg-zinc-200 text-zinc-900"
                      >
                        Auto-Onboard
                      </Button>
                    </div>
                  </div>
                ))}
              </div>
            ) : (
              <p className="text-xs text-zinc-500">
                {discovery?.message || "No claimable installation candidates found for your linked GitHub account."}
              </p>
            )}
          </div>
        </div>
      </div>
    </div>
  );
}
