"use client";

import React, { useEffect, useState } from "react";
import { apiClient, formatUserError } from "@/lib/api-client";
import { TestRetentionPolicy } from "@/types";
import { AlertCircle, Clock, Loader2 } from "lucide-react";
import { Button } from "@/components/ui/button";
import {
  Dialog,
  DialogClose,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog";
import { Input } from "@/components/ui/input";

interface RetentionPolicyModalProps {
  open: boolean;
  onClose: () => void;
  onSaved: (policy: TestRetentionPolicy) => void;
}

export function RetentionPolicyModal({ open, onClose, onSaved }: RetentionPolicyModalProps) {
  const [retainDays, setRetainDays] = useState("90");
  const [retainArtifactsDays, setRetainArtifactsDays] = useState("30");
  const [updatedAt, setUpdatedAt] = useState<string | null>(null);
  const [isLoading, setIsLoading] = useState(false);
  const [isSaving, setIsSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (!open) return;
    let active = true;
    setIsLoading(true);
    setError(null);
    apiClient
      .getTestingRetentionPolicy<TestRetentionPolicy>()
      .then((policy) => {
        if (!active || !policy) return;
        setRetainDays(String(policy.retainDays ?? 90));
        setRetainArtifactsDays(String(policy.retainArtifactsDays ?? 30));
        setUpdatedAt(policy.updatedAt || null);
      })
      .catch((err) => {
        if (active) setError(formatUserError(err, "Failed to load retention policy."));
      })
      .finally(() => {
        if (active) setIsLoading(false);
      });
    return () => {
      active = false;
    };
  }, [open]);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    const days = Number(retainDays);
    const artifactDays = Number(retainArtifactsDays);
    if (!Number.isFinite(days) || days < 1 || !Number.isFinite(artifactDays) || artifactDays < 1) {
      setError("Retention windows must be positive numbers of days.");
      return;
    }
    setIsSaving(true);
    setError(null);
    try {
      const updated = await apiClient.updateTestingRetentionPolicy<TestRetentionPolicy>({
        retainDays: Math.floor(days),
        retainArtifactsDays: Math.floor(artifactDays),
      });
      onSaved(updated);
      onClose();
    } catch (err) {
      setError(formatUserError(err, "Failed to update retention policy."));
    } finally {
      setIsSaving(false);
    }
  };

  return (
    <Dialog open={open} onOpenChange={(next) => !next && onClose()}>
      <DialogHeader>
        <div className="flex items-center justify-between w-full">
          <div className="flex items-center gap-2">
            <Clock className="h-4 w-4 text-zinc-300" />
            <DialogTitle>QA Data Retention Policy</DialogTitle>
          </div>
          <DialogClose onClose={onClose} />
        </div>
        <DialogDescription>
          Configure nightly automated cleanup windows for individual test results and uploaded test evidence artifacts. Run summary records remain preserved for audit traceability.
        </DialogDescription>
      </DialogHeader>

      {error && (
        <div className="my-2 flex items-center gap-2 rounded border border-rose-900/60 bg-rose-950/20 p-2.5 text-xs text-rose-300">
          <AlertCircle className="h-4 w-4 shrink-0 text-rose-400" />
          <span>{error}</span>
        </div>
      )}

      {isLoading ? (
        <div className="py-8 flex items-center justify-center text-xs text-zinc-400">
          <Loader2 className="h-4 w-4 animate-spin mr-2" />
          Loading workspace retention configuration...
        </div>
      ) : (
        <form onSubmit={handleSubmit} className="space-y-3 my-3">
          <div className="space-y-1">
            <label className="text-xs font-medium text-zinc-300">
              Retain Detailed Test Results (Days)
            </label>
            <Input
              type="number"
              min={1}
              max={3650}
              value={retainDays}
              onChange={(e) => setRetainDays(e.target.value)}
              className="h-8 text-xs font-mono"
              required
            />
          </div>

          <div className="space-y-1">
            <label className="text-xs font-medium text-zinc-300">
              Retain Test Artifacts &amp; Screenshots (Days)
            </label>
            <Input
              type="number"
              min={1}
              max={3650}
              value={retainArtifactsDays}
              onChange={(e) => setRetainArtifactsDays(e.target.value)}
              className="h-8 text-xs font-mono"
              required
            />
          </div>

          {updatedAt && (
            <div className="text-[11px] font-mono text-zinc-500">
              Last updated: {new Date(updatedAt).toLocaleString()}
            </div>
          )}

          <DialogFooter>
            <Button type="button" variant="outline" size="sm" onClick={onClose} className="h-8 text-xs border-[#26262C]">
              Cancel
            </Button>
            <Button
              type="submit"
              size="sm"
              disabled={isSaving}
              className="h-8 text-xs bg-zinc-100 hover:bg-zinc-200 text-zinc-900 font-medium"
            >
              {isSaving ? "Saving..." : "Save Policy"}
            </Button>
          </DialogFooter>
        </form>
      )}
    </Dialog>
  );
}
