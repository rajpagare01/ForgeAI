"use client";

import React from "react";
import { AlertCircle, Loader2, RefreshCw, User } from "lucide-react";
import {
  type AssignableMembersLoadState,
  formatMemberOptionLabel,
} from "@/lib/project-board-helpers";

interface MemberPickerProps {
  mode: "create" | "inline";
  membersState: AssignableMembersLoadState;
  value: string;
  currentAssigneeName?: string | null;
  disabled?: boolean;
  isSaving?: boolean;
  onChange: (userId: string) => void;
  onRetry: () => void;
  ariaLabel?: string;
}

export function MemberPicker({
  mode,
  membersState,
  value,
  currentAssigneeName,
  disabled = false,
  isSaving = false,
  onChange,
  onRetry,
  ariaLabel,
}: MemberPickerProps) {
  const canAssign = membersState.canAssign;
  const isLoading = membersState.status === "loading" || membersState.status === "idle";
  const isError = membersState.status === "error";
  const isEmpty = membersState.status === "empty";

  if (mode === "inline") {
    if (isLoading) {
      return (
        <span className="inline-flex items-center gap-1 text-[10px] text-zinc-400 font-mono">
          <Loader2 className="h-3 w-3 animate-spin" />
          <span>{currentAssigneeName || "Loading teammates..."}</span>
        </span>
      );
    }

    if (isError) {
      return (
        <div className="flex items-center gap-1.5 text-[10px]">
          <span className="inline-flex items-center gap-1 text-zinc-300 truncate max-w-[110px]" title={currentAssigneeName || "Unassigned"}>
            <User className="h-3 w-3 text-zinc-500 shrink-0" />
            {currentAssigneeName || "Unassigned"}
          </span>
          <button
            type="button"
            onClick={onRetry}
            className="inline-flex items-center gap-0.5 text-amber-400 hover:text-amber-300 underline cursor-pointer"
            title={membersState.errorMessage || "Could not load teammates"}
          >
            <RefreshCw className="h-2.5 w-2.5" />
            Retry
          </button>
        </div>
      );
    }

    if (!canAssign) {
      return (
        <span className="inline-flex items-center gap-1 text-[11px] text-zinc-400 truncate max-w-[140px]">
          <User className="h-3 w-3 text-zinc-500 shrink-0" />
          {currentAssigneeName || "Unassigned"}
        </span>
      );
    }

    const hasMissingPersistedAssignee =
      Boolean(value) && !membersState.members.some((m) => m.userId === value);

    return (
      <div className="flex items-center gap-1">
        {isSaving && <Loader2 className="h-3 w-3 animate-spin text-zinc-400 shrink-0" />}
        <select
          aria-label={ariaLabel || "Assign task"}
          value={value}
          disabled={disabled || isSaving}
          onChange={(e) => onChange(e.target.value)}
          className="max-w-[165px] rounded border border-[#26262C] bg-[#0E0E11] px-1.5 py-0.5 text-[10px] text-zinc-200 focus:outline-none focus:border-zinc-400 disabled:opacity-60"
        >
          <option value="">Unassigned</option>
          {hasMissingPersistedAssignee && (
            <option value={value} disabled>
              {currentAssigneeName || "Assigned teammate (inactive/outside scope)"}
            </option>
          )}
          {membersState.members.map((m) => (
            <option key={m.userId} value={m.userId}>
              {formatMemberOptionLabel(m)}
            </option>
          ))}
        </select>
        {isEmpty && (
          <span className="text-[10px] text-zinc-500" title="No eligible teammates">
            (No teammates)
          </span>
        )}
      </div>
    );
  }

  return (
    <div className="space-y-1.5">
      {isLoading ? (
        <div className="flex items-center gap-2 rounded-md border border-[#26262C] bg-[#09090B] px-3 py-2 text-xs text-zinc-400">
          <Loader2 className="h-3.5 w-3.5 animate-spin" />
          <span>Loading eligible teammates...</span>
        </div>
      ) : isError ? (
        <div className="rounded-md border border-rose-500/30 bg-rose-950/20 p-2.5 text-xs text-rose-300 flex items-center justify-between gap-2">
          <div className="flex items-center gap-1.5">
            <AlertCircle className="h-3.5 w-3.5 shrink-0 text-rose-400" />
            <span>{membersState.errorMessage || "Could not load teammates."}</span>
          </div>
          <button
            type="button"
            onClick={onRetry}
            className="inline-flex items-center gap-1 rounded border border-rose-500/40 bg-rose-950/50 px-2 py-0.5 text-[11px] text-rose-200 hover:bg-rose-900/50 cursor-pointer shrink-0"
          >
            <RefreshCw className="h-3 w-3" />
            Retry
          </button>
        </div>
      ) : (
        <>
          <select
            aria-label={ariaLabel || "Assignee"}
            value={canAssign ? value : ""}
            disabled={disabled || !canAssign}
            onChange={(e) => onChange(e.target.value)}
            className="w-full h-9 rounded-md border border-[#26262C] bg-[#09090B] px-2.5 text-xs text-zinc-200 focus:outline-none focus:border-zinc-400 disabled:opacity-60"
          >
            <option value="">Unassigned</option>
            {membersState.members.map((m) => (
              <option key={m.userId} value={m.userId}>
                {formatMemberOptionLabel(m)}
              </option>
            ))}
          </select>
          {isEmpty && (
            <p className="text-[11px] text-zinc-500">
              No eligible teammates available in this project scope. Task will remain Unassigned.
            </p>
          )}
          {!canAssign && (
            <p className="text-[11px] text-amber-400/90">
              Only an Owner, Admin, Project Manager, or authorized Team Lead can assign tasks.
            </p>
          )}
        </>
      )}
    </div>
  );
}
