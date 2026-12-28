"use client";

import React, { useEffect, useId, useState } from "react";
import { Loader2 } from "lucide-react";
import type { Project } from "@/types";
import { Button } from "@/components/ui/button";
import {
  Dialog,
  DialogClose,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog";
import { ConfirmDialog } from "@/components/ui/confirm-dialog";
import { Input } from "@/components/ui/input";

interface ProjectEditModalProps {
  open: boolean;
  project: Project | null;
  onOpenChange: (open: boolean) => void;
  onSave: (projectId: string, data: { name: string; description: string; status: string }) => Promise<void>;
  onArchive: (projectId: string) => Promise<void>;
}

export function ProjectEditModal({
  open,
  project,
  onOpenChange,
  onSave,
  onArchive,
}: ProjectEditModalProps) {
  const nameId = useId();
  const descId = useId();
  const statusId = useId();

  const [name, setName] = useState("");
  const [description, setDescription] = useState("");
  const [status, setStatus] = useState("ACTIVE");
  const [saving, setSaving] = useState(false);
  const [confirmArchiveOpen, setConfirmArchiveOpen] = useState(false);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);

  useEffect(() => {
    if (open && project) {
      setName(project.name || "");
      setDescription(project.description || "");
      setStatus(project.status || "ACTIVE");
      setErrorMsg(null);
      setConfirmArchiveOpen(false);
    }
  }, [open, project]);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!project || !name.trim()) return;
    setSaving(true);
    setErrorMsg(null);
    try {
      await onSave(project.id, { name: name.trim(), description, status });
      onOpenChange(false);
    } catch (err: unknown) {
      setErrorMsg(err instanceof Error ? err.message : "Failed to update project");
    } finally {
      setSaving(false);
    }
  };

  const handleArchive = async () => {
    if (!project) return;
    setSaving(true);
    setErrorMsg(null);
    try {
      await onArchive(project.id);
      setConfirmArchiveOpen(false);
      onOpenChange(false);
    } catch (err: unknown) {
      setErrorMsg(err instanceof Error ? err.message : "Failed to archive project");
    } finally {
      setSaving(false);
    }
  };

  return (
    <>
      <Dialog open={open} onOpenChange={(next) => !saving && onOpenChange(next)}>
        <DialogHeader>
          <div>
            <DialogTitle>Edit Project ({project?.key})</DialogTitle>
            <DialogDescription>
              Update project details or archive it while preserving immutable traceability &amp; audit trails.
            </DialogDescription>
          </div>
          <DialogClose onClose={() => !saving && onOpenChange(false)} />
        </DialogHeader>
        <form onSubmit={(e) => void handleSubmit(e)} className="mt-3 space-y-3">
          {errorMsg && (
            <div role="alert" className="rounded border border-rose-500/35 bg-rose-950/30 px-2.5 py-1.5 text-xs text-rose-200">
              {errorMsg}
            </div>
          )}
          <div>
            <label htmlFor={nameId} className="mb-1 block text-xs font-medium text-zinc-200">
              Project Name
            </label>
            <Input id={nameId} value={name} onChange={(e) => setName(e.target.value)} required />
          </div>
          <div>
            <label htmlFor={descId} className="mb-1 block text-xs font-medium text-zinc-200">
              Description
            </label>
            <textarea
              id={descId}
              rows={3}
              value={description}
              onChange={(e) => setDescription(e.target.value)}
              className="w-full rounded-md border border-[#2a2a33] bg-[#09090B] p-2 text-xs text-zinc-100 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-zinc-400/60"
            />
          </div>
          <div>
            <label htmlFor={statusId} className="mb-1 block text-xs font-medium text-zinc-200">
              Status
            </label>
            <select
              id={statusId}
              value={status}
              onChange={(e) => setStatus(e.target.value)}
              className="h-8 w-full rounded-md border border-[#2a2a33] bg-[#09090B] px-2 text-xs text-zinc-100 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-zinc-400/60"
            >
              <option value="ACTIVE">ACTIVE</option>
              <option value="COMPLETED">COMPLETED</option>
              <option value="ARCHIVED">ARCHIVED</option>
            </select>
          </div>
          <DialogFooter className="justify-between">
            <Button
              type="button"
              variant="destructive"
              onClick={() => setConfirmArchiveOpen(true)}
              disabled={saving}
            >
              Archive Project
            </Button>
            <div className="flex gap-2">
              <Button type="button" variant="ghost" onClick={() => onOpenChange(false)} disabled={saving}>
                Cancel
              </Button>
              <Button type="submit" disabled={saving} className="gap-1.5">
                {saving && <Loader2 className="h-3.5 w-3.5 animate-spin" />}
                {saving ? "Saving..." : "Save Project"}
              </Button>
            </div>
          </DialogFooter>
        </form>
      </Dialog>

      <ConfirmDialog
        open={confirmArchiveOpen}
        onOpenChange={setConfirmArchiveOpen}
        title={`Archive project "${project?.name || project?.key}"?`}
        description="The project will be archived from active boards. Immutable traceability links and audit history remain preserved."
        confirmLabel="Archive Project"
        isPending={saving}
        error={errorMsg}
        onConfirm={handleArchive}
      />
    </>
  );
}

export interface EditableRequirement {
  id: string;
  identifier?: string;
  reqKey?: string;
  title: string;
  description?: string;
  status: string;
}

interface RequirementEditModalProps {
  open: boolean;
  requirement: EditableRequirement | null;
  onOpenChange: (open: boolean) => void;
  onSave: (reqId: string, data: { title: string; description: string; status: string }) => Promise<void>;
  onDelete: (reqId: string) => Promise<void>;
}

export function RequirementEditModal({
  open,
  requirement,
  onOpenChange,
  onSave,
  onDelete,
}: RequirementEditModalProps) {
  const titleId = useId();
  const descId = useId();
  const statusId = useId();

  const [title, setTitle] = useState("");
  const [description, setDescription] = useState("");
  const [status, setStatus] = useState("DRAFT");
  const [saving, setSaving] = useState(false);
  const [confirmArchiveOpen, setConfirmArchiveOpen] = useState(false);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);

  useEffect(() => {
    if (open && requirement) {
      setTitle(requirement.title || "");
      setDescription(requirement.description || "");
      setStatus(requirement.status || "DRAFT");
      setErrorMsg(null);
      setConfirmArchiveOpen(false);
    }
  }, [open, requirement]);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!requirement || !title.trim()) return;
    setSaving(true);
    setErrorMsg(null);
    try {
      await onSave(requirement.id, { title: title.trim(), description, status });
      onOpenChange(false);
    } catch (err: unknown) {
      setErrorMsg(err instanceof Error ? err.message : "Failed to update spec");
    } finally {
      setSaving(false);
    }
  };

  const handleDelete = async () => {
    if (!requirement) return;
    setSaving(true);
    setErrorMsg(null);
    try {
      await onDelete(requirement.id);
      setConfirmArchiveOpen(false);
      onOpenChange(false);
    } catch (err: unknown) {
      setErrorMsg(err instanceof Error ? err.message : "Failed to archive spec");
    } finally {
      setSaving(false);
    }
  };

  const reqLabel = requirement?.identifier || requirement?.reqKey || "specification";

  return (
    <>
      <Dialog open={open} onOpenChange={(next) => !saving && onOpenChange(next)}>
        <DialogHeader>
          <div>
            <DialogTitle>Edit Spec ({reqLabel})</DialogTitle>
            <DialogDescription>Modify specification metadata or archive it.</DialogDescription>
          </div>
          <DialogClose onClose={() => !saving && onOpenChange(false)} />
        </DialogHeader>
        <form onSubmit={(e) => void handleSubmit(e)} className="mt-3 space-y-3">
          {errorMsg && (
            <div role="alert" className="rounded border border-rose-500/35 bg-rose-950/30 px-2.5 py-1.5 text-xs text-rose-200">
              {errorMsg}
            </div>
          )}
          <div>
            <label htmlFor={titleId} className="mb-1 block text-xs font-medium text-zinc-200">
              Title
            </label>
            <Input id={titleId} value={title} onChange={(e) => setTitle(e.target.value)} required />
          </div>
          <div>
            <label htmlFor={descId} className="mb-1 block text-xs font-medium text-zinc-200">
              Description
            </label>
            <textarea
              id={descId}
              rows={3}
              value={description}
              onChange={(e) => setDescription(e.target.value)}
              className="w-full rounded-md border border-[#2a2a33] bg-[#09090B] p-2 text-xs text-zinc-100 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-zinc-400/60"
            />
          </div>
          <div>
            <label htmlFor={statusId} className="mb-1 block text-xs font-medium text-zinc-200">
              Status
            </label>
            <select
              id={statusId}
              value={status}
              onChange={(e) => setStatus(e.target.value)}
              className="h-8 w-full rounded-md border border-[#2a2a33] bg-[#09090B] px-2 text-xs text-zinc-100 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-zinc-400/60"
            >
              <option value="DRAFT">DRAFT</option>
              <option value="ACTIVE">ACTIVE</option>
              <option value="COMPLETED">COMPLETED</option>
              <option value="DEPRECATED">DEPRECATED</option>
            </select>
          </div>
          <DialogFooter className="justify-between">
            <Button
              type="button"
              variant="destructive"
              onClick={() => setConfirmArchiveOpen(true)}
              disabled={saving}
            >
              Archive Spec
            </Button>
            <div className="flex gap-2">
              <Button type="button" variant="ghost" onClick={() => onOpenChange(false)} disabled={saving}>
                Cancel
              </Button>
              <Button type="submit" disabled={saving} className="gap-1.5">
                {saving && <Loader2 className="h-3.5 w-3.5 animate-spin" />}
                {saving ? "Saving..." : "Save Spec"}
              </Button>
            </div>
          </DialogFooter>
        </form>
      </Dialog>

      <ConfirmDialog
        open={confirmArchiveOpen}
        onOpenChange={setConfirmArchiveOpen}
        title={`Archive specification ${reqLabel}?`}
        description="This removes the requirement from active planning while retaining its audit record."
        confirmLabel="Archive Spec"
        isPending={saving}
        error={errorMsg}
        onConfirm={handleDelete}
      />
    </>
  );
}
