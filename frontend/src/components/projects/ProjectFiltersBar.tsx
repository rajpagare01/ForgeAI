"use client";

import React, { useState } from "react";
import {
  CheckSquare,
  Download,
  Filter,
  Search,
  SlidersHorizontal,
  X,
} from "lucide-react";
import type {
  AssignableMember,
  ProjectLabel,
  Sprint,
  TaskPriority,
  TaskSearchParams,
  TaskStatus,
  TaskType,
} from "@/types";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";

interface ProjectFiltersBarProps {
  filters: TaskSearchParams;
  labels: ProjectLabel[];
  members: AssignableMember[];
  sprints: Sprint[];
  selectedCount: number;
  isExporting?: boolean;
  isBulkUpdating?: boolean;
  onFiltersChange: (next: TaskSearchParams) => void;
  onResetFilters: () => void;
  onBulkUpdate: (payload: {
    status?: TaskStatus;
    priority?: TaskPriority;
    assigneeId?: string | null;
    clearAssignee?: boolean;
    sprintId?: string | null;
    clearSprint?: boolean;
  }) => Promise<void>;
  onClearSelection: () => void;
  onExport: (format: "csv" | "json") => void;
  onOpenWorkflowSettings: () => void;
}

export function ProjectFiltersBar({
  filters,
  labels,
  members,
  sprints,
  selectedCount,
  isExporting = false,
  isBulkUpdating = false,
  onFiltersChange,
  onResetFilters,
  onBulkUpdate,
  onClearSelection,
  onExport,
  onOpenWorkflowSettings,
}: ProjectFiltersBarProps) {
  const [bulkStatus, setBulkStatus] = useState<string>("");
  const [bulkPriority, setBulkPriority] = useState<string>("");
  const [bulkSprintId, setBulkSprintId] = useState<string>("");

  const hasActiveFilters = Boolean(
    filters.q ||
      filters.status ||
      filters.priority ||
      filters.taskType ||
      filters.assigneeId ||
      filters.labelId ||
      filters.overdue
  );

  const handleApplyBulk = async () => {
    const payload: {
      status?: TaskStatus;
      priority?: TaskPriority;
      sprintId?: string | null;
      clearSprint?: boolean;
    } = {};
    if (bulkStatus) payload.status = bulkStatus as TaskStatus;
    if (bulkPriority) payload.priority = bulkPriority as TaskPriority;
    if (bulkSprintId === "__BACKLOG__") {
      payload.clearSprint = true;
    } else if (bulkSprintId) {
      payload.sprintId = bulkSprintId;
    }
    if (Object.keys(payload).length === 0) return;
    await onBulkUpdate(payload);
    setBulkStatus("");
    setBulkPriority("");
    setBulkSprintId("");
  };

  return (
    <div className="space-y-2 rounded-lg border border-[#1C1C21] bg-[#0E0E11] p-3">
      <div className="flex flex-wrap items-center gap-2">
        <div className="min-w-[200px] flex-1">
          <Input
            value={filters.q || ""}
            onChange={(e) => onFiltersChange({ ...filters, q: e.target.value, page: 0 })}
            placeholder="Search key, title, or description..."
            icon={<Search className="h-3.5 w-3.5" />}
            aria-label="Filter items by keyword"
          />
        </div>

        <select
          value={filters.status || ""}
          onChange={(e) =>
            onFiltersChange({ ...filters, status: (e.target.value as TaskStatus) || "", page: 0 })
          }
          aria-label="Filter by status"
          className="h-8 rounded-md border border-[#26262C] bg-[#09090B] px-2 text-xs text-zinc-200 focus:outline-none"
        >
          <option value="">All Statuses</option>
          <option value="TODO">To Do</option>
          <option value="IN_PROGRESS">In Progress</option>
          <option value="IN_REVIEW">In Review</option>
          <option value="BLOCKED">Blocked</option>
          <option value="DONE">Done</option>
        </select>

        <select
          value={filters.priority || ""}
          onChange={(e) =>
            onFiltersChange({ ...filters, priority: (e.target.value as TaskPriority) || "", page: 0 })
          }
          aria-label="Filter by priority"
          className="h-8 rounded-md border border-[#26262C] bg-[#09090B] px-2 text-xs text-zinc-200 focus:outline-none"
        >
          <option value="">All Priorities</option>
          <option value="CRITICAL">Critical</option>
          <option value="HIGH">High</option>
          <option value="MEDIUM">Medium</option>
          <option value="LOW">Low</option>
        </select>

        <select
          value={filters.taskType || ""}
          onChange={(e) =>
            onFiltersChange({ ...filters, taskType: (e.target.value as TaskType) || "", page: 0 })
          }
          aria-label="Filter by item type"
          className="h-8 rounded-md border border-[#26262C] bg-[#09090B] px-2 text-xs text-zinc-200 focus:outline-none"
        >
          <option value="">All Types</option>
          <option value="EPIC">Epic</option>
          <option value="STORY">Story</option>
          <option value="TASK">Work Item</option>
          <option value="BUG">Bug</option>
          <option value="CHORE">Chore</option>
        </select>

        <select
          value={filters.assigneeId || ""}
          onChange={(e) =>
            onFiltersChange({ ...filters, assigneeId: e.target.value || undefined, page: 0 })
          }
          aria-label="Filter by assignee"
          className="h-8 rounded-md border border-[#26262C] bg-[#09090B] px-2 text-xs text-zinc-200 focus:outline-none"
        >
          <option value="">All Assignees</option>
          {members.map((m) => (
            <option key={m.userId} value={m.userId}>
              {m.displayName || m.username || m.email || m.userId}
            </option>
          ))}
        </select>

        <select
          value={filters.labelId || ""}
          onChange={(e) =>
            onFiltersChange({ ...filters, labelId: e.target.value || undefined, page: 0 })
          }
          aria-label="Filter by label"
          className="h-8 rounded-md border border-[#26262C] bg-[#09090B] px-2 text-xs text-zinc-200 focus:outline-none"
        >
          <option value="">All Labels</option>
          {labels.map((lbl) => (
            <option key={lbl.id} value={lbl.id}>
              {lbl.name}
            </option>
          ))}
        </select>

        <button
          type="button"
          onClick={() =>
            onFiltersChange({ ...filters, overdue: !filters.overdue, page: 0 })
          }
          className={`inline-flex h-8 items-center gap-1 rounded-md border px-2.5 text-xs transition-colors ${
            filters.overdue
              ? "border-rose-500/40 bg-rose-950/30 text-rose-300"
              : "border-[#26262C] bg-[#09090B] text-zinc-400 hover:text-zinc-200"
          }`}
        >
          <Filter className="h-3 w-3" />
          Overdue
        </button>

        {hasActiveFilters && (
          <Button type="button" variant="ghost" size="sm" onClick={onResetFilters}>
            <X className="mr-1 h-3 w-3" />
            Clear
          </Button>
        )}

        <div className="ml-auto flex items-center gap-1.5">
          <Button
            type="button"
            variant="outline"
            size="sm"
            onClick={() => onExport("csv")}
            disabled={isExporting}
          >
            <Download className="mr-1 h-3 w-3" />
            Export CSV
          </Button>
          <Button
            type="button"
            variant="outline"
            size="sm"
            onClick={() => onExport("json")}
            disabled={isExporting}
          >
            Export JSON
          </Button>
          <Button
            type="button"
            variant="secondary"
            size="sm"
            onClick={onOpenWorkflowSettings}
          >
            <SlidersHorizontal className="mr-1 h-3 w-3" />
            Columns & WIP
          </Button>
        </div>
      </div>

      {selectedCount > 0 && (
        <div className="flex flex-wrap items-center gap-2 rounded-md border border-indigo-500/30 bg-indigo-950/20 px-3 py-2">
          <span className="inline-flex items-center gap-1.5 text-xs font-medium text-indigo-300">
            <CheckSquare className="h-3.5 w-3.5" />
            {selectedCount} selected
          </span>

          <select
            value={bulkStatus}
            onChange={(e) => setBulkStatus(e.target.value)}
            aria-label="Bulk set status"
            className="h-7 rounded border border-[#26262C] bg-[#09090B] px-2 text-xs text-zinc-200"
          >
            <option value="">Set status...</option>
            <option value="TODO">To Do</option>
            <option value="IN_PROGRESS">In Progress</option>
            <option value="IN_REVIEW">In Review</option>
            <option value="BLOCKED">Blocked</option>
            <option value="DONE">Done</option>
          </select>

          <select
            value={bulkPriority}
            onChange={(e) => setBulkPriority(e.target.value)}
            aria-label="Bulk set priority"
            className="h-7 rounded border border-[#26262C] bg-[#09090B] px-2 text-xs text-zinc-200"
          >
            <option value="">Set priority...</option>
            <option value="CRITICAL">Critical</option>
            <option value="HIGH">High</option>
            <option value="MEDIUM">Medium</option>
            <option value="LOW">Low</option>
          </select>

          <select
            value={bulkSprintId}
            onChange={(e) => setBulkSprintId(e.target.value)}
            aria-label="Bulk move to sprint"
            className="h-7 rounded border border-[#26262C] bg-[#09090B] px-2 text-xs text-zinc-200"
          >
            <option value="">Move to sprint...</option>
            <option value="__BACKLOG__">Backlog</option>
            {sprints
              .filter((s) => s.status !== "COMPLETED")
              .map((s) => (
                <option key={s.id} value={s.id}>
                  {s.name} ({s.status})
                </option>
              ))}
          </select>

          <Button
            type="button"
            size="sm"
            onClick={handleApplyBulk}
            disabled={isBulkUpdating || (!bulkStatus && !bulkPriority && !bulkSprintId)}
          >
            {isBulkUpdating ? "Applying..." : "Apply Bulk"}
          </Button>
          <Button type="button" variant="ghost" size="sm" onClick={onClearSelection}>
            Cancel
          </Button>
        </div>
      )}
    </div>
  );
}
