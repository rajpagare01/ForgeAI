"use client";

import React, { useEffect, useState } from "react";
import type { WorkflowColumn } from "@/types";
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

interface WorkflowColumnsModalProps {
  open: boolean;
  columns: WorkflowColumn[];
  onOpenChange: (open: boolean) => void;
  onSave: (
    updated: Array<{
      statusKey: WorkflowColumn["statusKey"];
      displayName: string;
      position: number;
      wipLimit?: number | null;
      isTerminal: boolean;
    }>
  ) => Promise<void>;
}

export function WorkflowColumnsModal({
  open,
  columns,
  onOpenChange,
  onSave,
}: WorkflowColumnsModalProps) {
  const [draft, setDraft] = useState<WorkflowColumn[]>([]);
  const [saving, setSaving] = useState(false);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);

  useEffect(() => {
    if (open) {
      setDraft(columns.map((c) => ({ ...c })));
      setErrorMsg(null);
    }
  }, [open, columns]);

  const handleSave = async (e: React.FormEvent) => {
    e.preventDefault();
    setSaving(true);
    setErrorMsg(null);
    try {
      await onSave(
        draft.map((c, idx) => ({
          statusKey: c.statusKey,
          displayName: c.displayName.trim() || c.statusKey,
          position: idx,
          wipLimit: c.wipLimit != null && c.wipLimit >= 1 ? c.wipLimit : null,
          isTerminal: Boolean(c.isTerminal),
        }))
      );
      onOpenChange(false);
    } catch (err: unknown) {
      setErrorMsg(err instanceof Error ? err.message : "Failed to save workflow");
    } finally {
      setSaving(false);
    }
  };

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogHeader>
        <div>
          <DialogTitle>Kanban Columns & WIP Limits</DialogTitle>
          <DialogDescription>
            Customize column names and optional Work-In-Progress (WIP) limits.
          </DialogDescription>
        </div>
        <DialogClose onClose={() => onOpenChange(false)} />
      </DialogHeader>
      <form onSubmit={handleSave} className="mt-3 space-y-2.5">
        {errorMsg && (
          <div className="rounded border border-rose-500/30 bg-rose-950/30 px-2.5 py-1.5 text-xs text-rose-300">
            {errorMsg}
          </div>
        )}
        {draft.map((col, idx) => (
          <div
            key={col.statusKey}
            className="grid grid-cols-12 items-center gap-2 rounded border border-[#1C1C21] bg-[#09090B] p-2"
          >
            <span className="col-span-3 font-mono text-[11px] text-zinc-400">
              {col.statusKey}
            </span>
            <Input
              aria-label={`Display name for ${col.statusKey}`}
              className="col-span-5 h-7"
              value={col.displayName}
              onChange={(e) => {
                const next = [...draft];
                next[idx] = { ...next[idx], displayName: e.target.value };
                setDraft(next);
              }}
              placeholder="Display name"
            />
            <Input
              aria-label={`WIP limit for ${col.statusKey}`}
              className="col-span-2 h-7"
              type="number"
              min={1}
              placeholder="WIP"
              value={col.wipLimit ?? ""}
              onChange={(e) => {
                const val = e.target.value;
                const parsed = Number(val);
                const next = [...draft];
                next[idx] = {
                  ...next[idx],
                  wipLimit: val === "" || !Number.isFinite(parsed) ? null : Math.max(1, Math.floor(parsed)),
                };
                setDraft(next);
              }}
            />
            <label className="col-span-2 flex items-center gap-1 text-[11px] text-zinc-400">
              <input
                type="checkbox"
                checked={col.isTerminal}
                onChange={(e) => {
                  const next = [...draft];
                  next[idx] = { ...next[idx], isTerminal: e.target.checked };
                  setDraft(next);
                }}
              />
              Done
            </label>
          </div>
        ))}
        <DialogFooter>
          <Button type="button" variant="ghost" onClick={() => onOpenChange(false)}>
            Cancel
          </Button>
          <Button type="submit" disabled={saving}>
            {saving ? "Saving..." : "Save Workflow"}
          </Button>
        </DialogFooter>
      </form>
    </Dialog>
  );
}
