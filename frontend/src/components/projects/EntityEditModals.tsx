"use client";

import React, { useEffect, useState } from "react";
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
  const [name, setName] = useState("");
  const [description, setDescription] = useState("");
  const [status, setStatus] = useState("ACTIVE");
  const [saving, setSaving] = useState(false);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);

  useEffect(() => {
    if (open && project) {
      setName(project.name || "");
      setDescription(project.description || "");
      setStatus(project.status || "ACTIVE");
      setErrorMsg(null);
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
      onOpenChange(false);
    } catch (err: unknown) {
      setErrorMsg(err instanceof Error ? err.message : "Failed to archive project");
    } finally {
      setSaving(false);
    }
  };

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogHeader>
        <div>
          <DialogTitle>Edit Project ({project?.key})</DialogTitle>
          <DialogDescription>
            Update project details or archive it while preserving immutable traceability & audit trails.
          </DialogDescription>
        </div>
        <DialogClose onClose={() => onOpenChange(false)} />
      </DialogHeader>
      <form onSubmit={handleSubmit} className="mt-3 space-y-3">
        {errorMsg && (
          <div className="rounded border border-rose-500/30 bg-rose-950/30 px-2.5 py-1.5 text-xs text-rose-300">
            {errorMsg}
          </div>
        )}
        <div>
          <label className="mb-1 block text-xs text-zinc-300">Project Name</label>
          <Input value={name} onChange={(e) => setName(e.target.value)} required />
        </div>
        <div>
          <label className="mb-1 block text-xs text-zinc-300">Description</label>
          <textarea
            rows={3}
            value={description}
            onChange={(e) => setDescription(e.target.value)}
            className="w-full rounded-md border border-[#26262C] bg-[#09090B] p-2 text-xs text-zinc-100"
          />
        </div>
        <div>
          <label className="mb-1 block text-xs text-zinc-300">Status</label>
          <select
            value={status}
            onChange={(e) => setStatus(e.target.value)}
            className="h-8 w-full rounded-md border border-[#26262C] bg-[#09090B] px-2 text-xs text-zinc-100"
          >
            <option value="ACTIVE">ACTIVE</option>
            <option value="COMPLETED">COMPLETED</option>
            <option value="ARCHIVED">ARCHIVED</option>
          </select>
        </div>
        <DialogFooter className="justify-between">
          <Button type="button" variant="destructive" onClick={handleArchive} disabled={saving}>
            Archive Project
          </Button>
          <div className="flex gap-2">
            <Button type="button" variant="ghost" onClick={() => onOpenChange(false)}>
              Cancel
            </Button>
            <Button type="submit" disabled={saving}>
              {saving ? "Saving..." : "Save Project"}
            </Button>
          </div>
        </DialogFooter>
      </form>
    </Dialog>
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
  const [title, setTitle] = useState("");
  const [description, setDescription] = useState("");
  const [status, setStatus] = useState("DRAFT");
  const [saving, setSaving] = useState(false);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);

  useEffect(() => {
    if (open && requirement) {
      setTitle(requirement.title || "");
      setDescription(requirement.description || "");
      setStatus(requirement.status || "DRAFT");
      setErrorMsg(null);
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
      onOpenChange(false);
    } catch (err: unknown) {
      setErrorMsg(err instanceof Error ? err.message : "Failed to archive spec");
    } finally {
      setSaving(false);
    }
  };

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogHeader>
        <div>
          <DialogTitle>
            Edit Spec ({requirement?.identifier || requirement?.reqKey})
          </DialogTitle>
          <DialogDescription>Modify specification metadata or archive it.</DialogDescription>
        </div>
        <DialogClose onClose={() => onOpenChange(false)} />
      </DialogHeader>
      <form onSubmit={handleSubmit} className="mt-3 space-y-3">
        {errorMsg && (
          <div className="rounded border border-rose-500/30 bg-rose-950/30 px-2.5 py-1.5 text-xs text-rose-300">
            {errorMsg}
          </div>
        )}
        <div>
          <label className="mb-1 block text-xs text-zinc-300">Title</label>
          <Input value={title} onChange={(e) => setTitle(e.target.value)} required />
        </div>
        <div>
          <label className="mb-1 block text-xs text-zinc-300">Description</label>
          <textarea
            rows={3}
            value={description}
            onChange={(e) => setDescription(e.target.value)}
            className="w-full rounded-md border border-[#26262C] bg-[#09090B] p-2 text-xs text-zinc-100"
          />
        </div>
        <div>
          <label className="mb-1 block text-xs text-zinc-300">Status</label>
          <select
            value={status}
            onChange={(e) => setStatus(e.target.value)}
            className="h-8 w-full rounded-md border border-[#26262C] bg-[#09090B] px-2 text-xs text-zinc-100"
          >
            <option value="DRAFT">DRAFT</option>
            <option value="ACTIVE">ACTIVE</option>
            <option value="COMPLETED">COMPLETED</option>
            <option value="DEPRECATED">DEPRECATED</option>
          </select>
        </div>
        <DialogFooter className="justify-between">
          <Button type="button" variant="destructive" onClick={handleDelete} disabled={saving}>
            Archive Spec
          </Button>
          <div className="flex gap-2">
            <Button type="button" variant="ghost" onClick={() => onOpenChange(false)}>
              Cancel
            </Button>
            <Button type="submit" disabled={saving}>
              {saving ? "Saving..." : "Save Spec"}
            </Button>
          </div>
        </DialogFooter>
      </form>
    </Dialog>
  );
}
