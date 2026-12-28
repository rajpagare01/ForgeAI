"use client";

import React, { useEffect, useId, useRef, useState } from "react";
import { useTenant } from "@/lib/tenant-context";
import { Building2, Check, ChevronDown, Loader2, Plus, User } from "lucide-react";
import { formatUserError } from "@/lib/api-client";
import { useToast } from "@/components/ui/toast";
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

export const OrgSwitcher: React.FC = () => {
  const {
    activeWorkspace,
    isPersonalWorkspace,
    switchToPersonalWorkspace,
    switchOrganization,
    organizations,
    currentOrg,
    addOrganization,
  } = useTenant();
  const toast = useToast();

  const [isOpen, setIsOpen] = useState(false);
  const [showNewModal, setShowNewModal] = useState(false);
  const [newOrgName, setNewOrgName] = useState("");
  const [creating, setCreating] = useState(false);
  const [createError, setCreateError] = useState<string | null>(null);
  const wrapperRef = useRef<HTMLDivElement>(null);
  const orgNameInputId = useId();

  useEffect(() => {
    if (!isOpen) return;
    const onOutside = (e: MouseEvent) => {
      if (wrapperRef.current && !wrapperRef.current.contains(e.target as Node)) {
        setIsOpen(false);
      }
    };
    const onEsc = (e: KeyboardEvent) => {
      if (e.key === "Escape") setIsOpen(false);
    };
    document.addEventListener("mousedown", onOutside);
    document.addEventListener("keydown", onEsc);
    return () => {
      document.removeEventListener("mousedown", onOutside);
      document.removeEventListener("keydown", onEsc);
    };
  }, [isOpen]);

  const handleCreate = async (e: React.FormEvent) => {
    e.preventDefault();
    const trimmed = newOrgName.trim();
    if (!trimmed) return;
    setCreating(true);
    setCreateError(null);
    try {
      await addOrganization(trimmed);
      toast.success(`Organization "${trimmed}" created.`);
      setNewOrgName("");
      setShowNewModal(false);
      setIsOpen(false);
    } catch (err) {
      const msg = formatUserError(err, "Failed to create organization.");
      setCreateError(msg);
      toast.error(msg);
    } finally {
      setCreating(false);
    }
  };

  const displayName = isPersonalWorkspace
    ? activeWorkspace?.name || "Personal Workspace"
    : currentOrg?.name || "Select Organization";

  return (
    <div ref={wrapperRef} className="relative">
      <button
        type="button"
        onClick={() => setIsOpen((prev) => !prev)}
        aria-expanded={isOpen}
        aria-haspopup="menu"
        aria-label="Switch workspace or organization"
        className="flex h-8 w-full items-center justify-between gap-2 px-2.5 rounded-md border border-[#26262C] bg-[#0E0E11] hover:bg-[#141418] hover:border-zinc-600 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-zinc-400 transition-colors text-xs font-medium text-zinc-100 cursor-pointer"
        title="Switch Workspace or Organization"
      >
        <div className="flex items-center gap-2 min-w-0">
          <div className="flex h-4 w-4 shrink-0 items-center justify-center rounded bg-zinc-800 text-zinc-200 text-[10px]">
            {isPersonalWorkspace ? (
              <User className="h-3 w-3" />
            ) : (
              <Building2 className="h-3 w-3" />
            )}
          </div>
          <span className="truncate text-[11px]">{displayName}</span>
        </div>
        <ChevronDown className="h-3.5 w-3.5 shrink-0 text-zinc-400" />
      </button>

      {isOpen && (
        <div
          role="menu"
          className="absolute left-0 mt-1 w-64 max-w-[calc(100vw-2rem)] rounded-lg border border-[#26262C] bg-[#0E0E11] p-1.5 shadow-2xl z-50"
        >
          {/* Personal Workspace Section */}
          <div className="px-2 pt-1 pb-1 text-[10px] font-mono font-medium uppercase tracking-wider text-zinc-400">
            Personal Workspace
          </div>
          <div className="space-y-0.5">
            <button
              type="button"
              role="menuitem"
              onClick={() => {
                void switchToPersonalWorkspace();
                setIsOpen(false);
              }}
              className={`flex w-full items-center justify-between rounded-md px-2 py-1.5 text-left text-xs transition-colors focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-zinc-400 cursor-pointer ${
                isPersonalWorkspace
                  ? "bg-zinc-900 text-zinc-100 border border-zinc-700"
                  : "text-zinc-200 border border-transparent hover:bg-zinc-900/60"
              }`}
            >
              <div className="flex items-center gap-2 truncate">
                <div className="flex h-5 w-5 shrink-0 items-center justify-center rounded bg-zinc-800 text-zinc-200 text-[10px]">
                  <User className="h-3 w-3" />
                </div>
                <div className="truncate">
                  <div className="font-medium text-zinc-100 truncate text-[11px]">
                    Personal Workspace
                  </div>
                  <div className="text-[10px] text-zinc-400 font-mono truncate">
                    Private projects &amp; repos
                  </div>
                </div>
              </div>
              {isPersonalWorkspace && <Check className="h-3.5 w-3.5 shrink-0 text-zinc-100" />}
            </button>
          </div>

          {/* Organizations Section */}
          <div className="mt-2 px-2 pt-1.5 pb-1 border-t border-[#1C1C21] text-[10px] font-mono font-medium uppercase tracking-wider text-zinc-400">
            Organizations
          </div>
          <div className="space-y-0.5 max-h-52 overflow-y-auto">
            {organizations.length === 0 ? (
              <div className="px-2 py-1.5 text-[11px] text-zinc-400 italic">
                No organizations joined
              </div>
            ) : (
              organizations.map((org) => {
                const isSelected = !isPersonalWorkspace && org.id === currentOrg?.id;
                return (
                  <button
                    key={org.id}
                    type="button"
                    role="menuitem"
                    onClick={() => {
                      switchOrganization(org.id);
                      setIsOpen(false);
                    }}
                    className={`flex w-full items-center justify-between rounded-md px-2 py-1.5 text-left text-xs transition-colors focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-zinc-400 cursor-pointer ${
                      isSelected
                        ? "bg-zinc-900 text-zinc-100 border border-zinc-700"
                        : "text-zinc-200 border border-transparent hover:bg-zinc-900/60"
                    }`}
                  >
                    <div className="flex items-center gap-2 truncate">
                      <div className="flex h-5 w-5 shrink-0 items-center justify-center rounded bg-zinc-800 text-[10px] font-bold text-zinc-200">
                        {org.name.charAt(0).toUpperCase()}
                      </div>
                      <div className="truncate">
                        <div className="font-medium text-zinc-100 truncate text-[11px]">
                          {org.name}
                        </div>
                        <div className="text-[10px] text-zinc-400 font-mono truncate">
                          {org.slug}
                        </div>
                      </div>
                    </div>
                    {isSelected && <Check className="h-3.5 w-3.5 shrink-0 text-zinc-100" />}
                  </button>
                );
              })
            )}
          </div>

          <div className="mt-1.5 pt-1.5 border-t border-[#1C1C21]">
            <button
              type="button"
              role="menuitem"
              onClick={() => {
                setCreateError(null);
                setShowNewModal(true);
                setIsOpen(false);
              }}
              className="flex w-full items-center gap-1.5 rounded-md px-2 py-1.5 text-left text-[11px] font-medium text-zinc-300 hover:text-white hover:bg-zinc-900/60 focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-zinc-400 transition-colors cursor-pointer"
            >
              <Plus className="h-3.5 w-3.5" />
              Create New Organization
            </button>
          </div>
        </div>
      )}

      <Dialog
        open={showNewModal}
        onOpenChange={(open) => {
          if (!creating) {
            setShowNewModal(open);
            setCreateError(null);
          }
        }}
        maxWidthClass="max-w-sm"
      >
        <DialogHeader>
          <div>
            <DialogTitle>Create Organization</DialogTitle>
            <DialogDescription>
              Add a new tenant workspace with isolated governance scopes.
            </DialogDescription>
          </div>
          <DialogClose onClose={() => !creating && setShowNewModal(false)} />
        </DialogHeader>
        <form onSubmit={(e) => void handleCreate(e)} className="mt-3 space-y-3">
          {createError && (
            <div
              role="alert"
              className="rounded-md border border-rose-500/35 bg-rose-950/25 px-2.5 py-1.5 text-xs text-rose-200"
            >
              {createError}
            </div>
          )}
          <div className="space-y-1">
            <label htmlFor={orgNameInputId} className="block text-xs font-medium text-zinc-200">
              Organization Name
            </label>
            <Input
              id={orgNameInputId}
              type="text"
              placeholder="e.g. Acme Security Platform"
              value={newOrgName}
              onChange={(e) => setNewOrgName(e.target.value)}
              autoFocus
              required
            />
          </div>
          <DialogFooter>
            <Button
              type="button"
              variant="outline"
              size="sm"
              disabled={creating}
              onClick={() => setShowNewModal(false)}
            >
              Cancel
            </Button>
            <Button type="submit" size="sm" disabled={!newOrgName.trim() || creating} className="gap-1.5">
              {creating && <Loader2 className="h-3.5 w-3.5 animate-spin" />}
              {creating ? "Creating..." : "Create Organization"}
            </Button>
          </DialogFooter>
        </form>
      </Dialog>
    </div>
  );
};
