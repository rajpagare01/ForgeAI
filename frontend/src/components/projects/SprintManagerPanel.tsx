"use client";

import React, { useState } from "react";
import {
  Activity,
  BarChart3,
  Calendar,
  CheckCircle2,
  Flag,
  Play,
  Plus,
  Zap,
} from "lucide-react";
import type { Milestone, ProjectAnalytics, Sprint } from "@/types";
import { Badge } from "@/components/ui/badge";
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

interface SprintManagerPanelProps {
  sprints: Sprint[];
  milestones: Milestone[];
  analytics: ProjectAnalytics | null;
  activeScope: string; // "ALL" | "BACKLOG" | sprintId
  canManage: boolean;
  onSelectScope: (scope: string) => void;
  onCreateSprint: (data: {
    name: string;
    goal?: string;
    startDate?: string;
    endDate?: string;
  }) => Promise<void>;
  onStartSprint: (sprintId: string) => Promise<void>;
  onCompleteSprint: (sprintId: string, nextSprintId?: string | null) => Promise<void>;
  onCreateMilestone: (data: {
    title: string;
    description?: string;
    targetDate?: string;
  }) => Promise<void>;
}

export function SprintManagerPanel({
  sprints,
  milestones,
  analytics,
  activeScope,
  canManage,
  onSelectScope,
  onCreateSprint,
  onStartSprint,
  onCompleteSprint,
  onCreateMilestone,
}: SprintManagerPanelProps) {
  const [showCreateSprint, setShowCreateSprint] = useState(false);
  const [sprintName, setSprintName] = useState("");
  const [sprintGoal, setSprintGoal] = useState("");
  const [sprintStart, setSprintStart] = useState("");
  const [sprintEnd, setSprintEnd] = useState("");
  const [sprintSubmitting, setSprintSubmitting] = useState(false);
  const [sprintError, setSprintError] = useState<string | null>(null);

  const [completeModalSprint, setCompleteModalSprint] = useState<Sprint | null>(null);
  const [rolloverTargetId, setRolloverTargetId] = useState<string>("");

  const [showCreateMilestone, setShowCreateMilestone] = useState(false);
  const [milestoneTitle, setMilestoneTitle] = useState("");
  const [milestoneDate, setMilestoneDate] = useState("");

  const activeSprint = sprints.find((s) => s.status === "ACTIVE") || null;
  const plannedSprints = sprints.filter((s) => s.status === "PLANNED");

  const handleCreateSprint = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!sprintName.trim()) return;
    setSprintSubmitting(true);
    setSprintError(null);
    try {
      await onCreateSprint({
        name: sprintName.trim(),
        goal: sprintGoal.trim() || undefined,
        startDate: sprintStart ? new Date(sprintStart).toISOString() : undefined,
        endDate: sprintEnd ? new Date(sprintEnd).toISOString() : undefined,
      });
      setSprintName("");
      setSprintGoal("");
      setSprintStart("");
      setSprintEnd("");
      setShowCreateSprint(false);
    } catch (err: unknown) {
      setSprintError(err instanceof Error ? err.message : "Failed to create sprint");
    } finally {
      setSprintSubmitting(false);
    }
  };

  const handleConfirmComplete = async () => {
    if (!completeModalSprint) return;
    setSprintSubmitting(true);
    setSprintError(null);
    try {
      await onCompleteSprint(completeModalSprint.id, rolloverTargetId || null);
      setCompleteModalSprint(null);
      setRolloverTargetId("");
    } catch (err: unknown) {
      setSprintError(err instanceof Error ? err.message : "Failed to complete sprint");
    } finally {
      setSprintSubmitting(false);
    }
  };

  const handleCreateMilestone = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!milestoneTitle.trim()) return;
    setSprintSubmitting(true);
    try {
      await onCreateMilestone({
        title: milestoneTitle.trim(),
        targetDate: milestoneDate ? new Date(milestoneDate).toISOString() : undefined,
      });
      setMilestoneTitle("");
      setMilestoneDate("");
      setShowCreateMilestone(false);
    } finally {
      setSprintSubmitting(false);
    }
  };

  return (
    <div className="space-y-3 rounded-lg border border-[#1C1C21] bg-[#0E0E11] p-3">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="flex flex-wrap items-center gap-1.5">
          <span className="mr-1 inline-flex items-center gap-1 text-[11px] font-mono uppercase tracking-wider text-zinc-400">
            <Zap className="h-3.5 w-3.5 text-indigo-400" />
            Sprints & Delivery
          </span>
          <button
            type="button"
            onClick={() => onSelectScope("ALL")}
            className={`rounded-md border px-2 py-1 text-xs font-mono transition-colors ${
              activeScope === "ALL"
                ? "border-zinc-400 bg-zinc-800 text-white"
                : "border-[#26262C] bg-[#09090B] text-zinc-400 hover:text-zinc-200"
            }`}
          >
            All Board Items
          </button>
          <button
            type="button"
            onClick={() => onSelectScope("BACKLOG")}
            className={`rounded-md border px-2 py-1 text-xs font-mono transition-colors ${
              activeScope === "BACKLOG"
                ? "border-zinc-400 bg-zinc-800 text-white"
                : "border-[#26262C] bg-[#09090B] text-zinc-400 hover:text-zinc-200"
            }`}
          >
            Backlog
          </button>
          {sprints.map((s) => (
            <button
              key={s.id}
              type="button"
              onClick={() => onSelectScope(s.id)}
              className={`inline-flex items-center gap-1.5 rounded-md border px-2 py-1 text-xs font-mono transition-colors ${
                activeScope === s.id
                  ? "border-indigo-400/60 bg-indigo-950/40 text-indigo-200"
                  : "border-[#26262C] bg-[#09090B] text-zinc-400 hover:text-zinc-200"
              }`}
            >
              <span>{s.name}</span>
              <span
                className={`rounded px-1 text-[10px] ${
                  s.status === "ACTIVE"
                    ? "bg-emerald-500/20 text-emerald-300"
                    : s.status === "COMPLETED"
                    ? "bg-zinc-800 text-zinc-400"
                    : "bg-amber-500/20 text-amber-300"
                }`}
              >
                {s.status}
              </span>
            </button>
          ))}
        </div>

        {canManage && (
          <div className="flex items-center gap-1.5">
            {activeSprint && (
              <Button
                type="button"
                variant="outline"
                size="sm"
                onClick={() => {
                  setCompleteModalSprint(activeSprint);
                  setSprintError(null);
                }}
              >
                <CheckCircle2 className="mr-1 h-3.5 w-3.5 text-emerald-400" />
                Complete Sprint
              </Button>
            )}
            {!activeSprint && plannedSprints.length > 0 && (
              <Button
                type="button"
                variant="outline"
                size="sm"
                onClick={() => onStartSprint(plannedSprints[0].id)}
              >
                <Play className="mr-1 h-3.5 w-3.5 text-emerald-400" />
                Start {plannedSprints[0].name}
              </Button>
            )}
            <Button
              type="button"
              variant="secondary"
              size="sm"
              onClick={() => setShowCreateMilestone(true)}
            >
              <Flag className="mr-1 h-3 w-3" />
              New Milestone
            </Button>
            <Button
              type="button"
              variant="secondary"
              size="sm"
              onClick={() => {
                setShowCreateSprint(true);
                setSprintError(null);
              }}
            >
              <Plus className="mr-1 h-3.5 w-3.5" />
              New Sprint
            </Button>
          </div>
        )}
      </div>

      {sprintError && (
        <div className="rounded border border-rose-500/30 bg-rose-950/30 px-2.5 py-1.5 text-xs text-rose-300">
          {sprintError}
        </div>
      )}

      {analytics && (
        <div className="grid grid-cols-2 gap-2 pt-1 sm:grid-cols-4">
          <div className="rounded border border-[#1C1C21] bg-[#09090B] px-2.5 py-1.5">
            <div className="flex items-center gap-1 text-[10px] font-mono text-zinc-500">
              <Activity className="h-3 w-3" /> Avg Cycle Time
            </div>
            <div className="mt-0.5 font-mono text-xs text-zinc-100">
              {analytics.averageCycleTimeHours != null ? `${analytics.averageCycleTimeHours}h` : "—"}
            </div>
          </div>
          <div className="rounded border border-[#1C1C21] bg-[#09090B] px-2.5 py-1.5">
            <div className="flex items-center gap-1 text-[10px] font-mono text-zinc-500">
              <Calendar className="h-3 w-3" /> Avg Lead Time
            </div>
            <div className="mt-0.5 font-mono text-xs text-zinc-100">
              {analytics.averageLeadTimeHours != null ? `${analytics.averageLeadTimeHours}h` : "—"}
            </div>
          </div>
          <div className="rounded border border-[#1C1C21] bg-[#09090B] px-2.5 py-1.5">
            <div className="flex items-center gap-1 text-[10px] font-mono text-zinc-500">
              <BarChart3 className="h-3 w-3" /> Overdue Items
            </div>
            <div className="mt-0.5 font-mono text-xs text-rose-300">
              {analytics.overdueCount}
            </div>
          </div>
          <div className="rounded border border-[#1C1C21] bg-[#09090B] px-2.5 py-1.5">
            <div className="flex items-center gap-1 text-[10px] font-mono text-zinc-500">
              <Flag className="h-3 w-3" /> Milestones ({milestones.length})
            </div>
            <div className="mt-0.5 truncate font-mono text-xs text-zinc-300">
              {milestones.length > 0 ? milestones[0].title : "None planned"}
            </div>
          </div>
        </div>
      )}

      {analytics && analytics.velocitySeries.length > 0 && (
        <div className="flex flex-wrap items-center gap-2 border-t border-[#1C1C21] pt-2 text-[11px] font-mono text-zinc-400">
          <span className="text-zinc-500">Velocity:</span>
          {analytics.velocitySeries.slice(0, 4).map((v) => (
            <Badge key={v.sprintId} variant="secondary">
              {v.sprintName}: {v.completedPoints}/{v.committedPoints} pts
            </Badge>
          ))}
        </div>
      )}

      <Dialog open={showCreateSprint} onOpenChange={setShowCreateSprint}>
        <DialogHeader>
          <div>
            <DialogTitle>Create Sprint</DialogTitle>
            <DialogDescription>Plan a timeboxed delivery iteration for the project board.</DialogDescription>
          </div>
          <DialogClose onClose={() => setShowCreateSprint(false)} />
        </DialogHeader>
        <form onSubmit={handleCreateSprint} className="mt-3 space-y-3">
          <div>
            <label className="mb-1 block text-xs text-zinc-300">Sprint Name</label>
            <Input
              value={sprintName}
              onChange={(e) => setSprintName(e.target.value)}
              placeholder="e.g., Sprint 4 — Hardening"
              required
            />
          </div>
          <div>
            <label className="mb-1 block text-xs text-zinc-300">Goal</label>
            <Input
              value={sprintGoal}
              onChange={(e) => setSprintGoal(e.target.value)}
              placeholder="Deliver OAuth RBAC and E2E reliability"
            />
          </div>
          <div className="grid grid-cols-2 gap-3">
            <div>
              <label className="mb-1 block text-xs text-zinc-300">Start Date</label>
              <Input type="date" value={sprintStart} onChange={(e) => setSprintStart(e.target.value)} />
            </div>
            <div>
              <label className="mb-1 block text-xs text-zinc-300">End Date</label>
              <Input type="date" value={sprintEnd} onChange={(e) => setSprintEnd(e.target.value)} />
            </div>
          </div>
          <DialogFooter>
            <Button type="button" variant="ghost" onClick={() => setShowCreateSprint(false)}>
              Cancel
            </Button>
            <Button type="submit" disabled={sprintSubmitting}>
              {sprintSubmitting ? "Saving..." : "Save Sprint"}
            </Button>
          </DialogFooter>
        </form>
      </Dialog>

      <Dialog open={Boolean(completeModalSprint)} onOpenChange={(o) => !o && setCompleteModalSprint(null)}>
        <DialogHeader>
          <div>
            <DialogTitle>Complete {completeModalSprint?.name}</DialogTitle>
            <DialogDescription>
              Unfinished items (status != DONE) can roll into the next planned sprint or return to the backlog.
            </DialogDescription>
          </div>
          <DialogClose onClose={() => setCompleteModalSprint(null)} />
        </DialogHeader>
        <div className="mt-3 space-y-3">
          <div>
            <label className="mb-1 block text-xs text-zinc-300">Move unfinished items to</label>
            <select
              value={rolloverTargetId}
              onChange={(e) => setRolloverTargetId(e.target.value)}
              className="h-9 w-full rounded-md border border-[#26262C] bg-[#09090B] px-2.5 text-xs text-zinc-200"
            >
              <option value="">Project Backlog</option>
              {sprints
                .filter((s) => s.id !== completeModalSprint?.id && s.status !== "COMPLETED")
                .map((s) => (
                  <option key={s.id} value={s.id}>
                    {s.name} ({s.status})
                  </option>
                ))}
            </select>
          </div>
          <DialogFooter>
            <Button type="button" variant="ghost" onClick={() => setCompleteModalSprint(null)}>
              Cancel
            </Button>
            <Button type="button" onClick={handleConfirmComplete} disabled={sprintSubmitting}>
              {sprintSubmitting ? "Completing..." : "Confirm Complete"}
            </Button>
          </DialogFooter>
        </div>
      </Dialog>

      <Dialog open={showCreateMilestone} onOpenChange={setShowCreateMilestone}>
        <DialogHeader>
          <div>
            <DialogTitle>Create Milestone</DialogTitle>
            <DialogDescription>Track major release deadlines across sprints.</DialogDescription>
          </div>
          <DialogClose onClose={() => setShowCreateMilestone(false)} />
        </DialogHeader>
        <form onSubmit={handleCreateMilestone} className="mt-3 space-y-3">
          <div>
            <label className="mb-1 block text-xs text-zinc-300">Milestone Title</label>
            <Input
              value={milestoneTitle}
              onChange={(e) => setMilestoneTitle(e.target.value)}
              placeholder="e.g., v2.0 Production GA"
              required
            />
          </div>
          <div>
            <label className="mb-1 block text-xs text-zinc-300">Target Date</label>
            <Input type="date" value={milestoneDate} onChange={(e) => setMilestoneDate(e.target.value)} />
          </div>
          <DialogFooter>
            <Button type="button" variant="ghost" onClick={() => setShowCreateMilestone(false)}>
              Cancel
            </Button>
            <Button type="submit" disabled={sprintSubmitting}>
              {sprintSubmitting ? "Saving..." : "Save Milestone"}
            </Button>
          </DialogFooter>
        </form>
      </Dialog>
    </div>
  );
}
