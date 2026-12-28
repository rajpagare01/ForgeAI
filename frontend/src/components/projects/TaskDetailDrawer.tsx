"use client";

import React, { useCallback, useEffect, useState } from "react";
import {
  Activity,
  Download,
  Eye,
  GitBranch,
  Link2,
  MessageSquare,
  Paperclip,
  Plus,
  Send,
  Tag,
  Trash2,
  X,
} from "lucide-react";
import type {
  DependencyType,
  Milestone,
  ProjectLabel,
  Sprint,
  Task,
  TaskActivityLog,
  TaskAttachment,
  TaskComment,
  TaskDependency,
  TaskPriority,
  TaskStatus,
  TaskType,
  TaskWatcher,
} from "@/types";
import { apiClient } from "@/lib/api-client";
import type { AssignableMembersLoadState } from "@/lib/project-board-helpers";
import { MemberPicker } from "@/components/projects/MemberPicker";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";

interface TaskDetailDrawerProps {
  open: boolean;
  task: Task | null;
  projectId: string;
  allTasks: Task[];
  sprints: Sprint[];
  milestones: Milestone[];
  labels: ProjectLabel[];
  membersState: AssignableMembersLoadState;
  currentUserId?: string | null;
  onClose: () => void;
  onTaskSaved: (updated: Task) => void;
  onTaskDeleted: (taskId: string) => void;
  onSubtaskCreated: (created: Task) => void;
  onLabelCreated: (created: ProjectLabel) => void;
  onRetryMembers: () => void;
}

type DrawerTab = "details" | "relations" | "discussion" | "activity";

export function TaskDetailDrawer({
  open,
  task,
  projectId,
  allTasks,
  sprints,
  milestones,
  labels,
  membersState,
  currentUserId,
  onClose,
  onTaskSaved,
  onTaskDeleted,
  onSubtaskCreated,
  onLabelCreated,
  onRetryMembers,
}: TaskDetailDrawerProps) {
  const [tab, setTab] = useState<DrawerTab>("details");
  const [title, setTitle] = useState("");
  const [description, setDescription] = useState("");
  const [status, setStatus] = useState<TaskStatus>("TODO");
  const [priority, setPriority] = useState<TaskPriority>("MEDIUM");
  const [taskType, setTaskType] = useState<TaskType>("TASK");
  const [assigneeId, setAssigneeId] = useState("");
  const [sprintId, setSprintId] = useState("");
  const [milestoneId, setMilestoneId] = useState("");
  const [parentTaskId, setParentTaskId] = useState("");
  const [startDate, setStartDate] = useState("");
  const [dueDate, setDueDate] = useState("");
  const [storyPoints, setStoryPoints] = useState("");
  const [estimatedHours, setEstimatedHours] = useState("");
  const [loggedHours, setLoggedHours] = useState("");
  const [selectedLabelIds, setSelectedLabelIds] = useState<string[]>([]);

  const [newLabelName, setNewLabelName] = useState("");
  const [newLabelColor, setNewLabelColor] = useState("#6366f1");

  const [dependencies, setDependencies] = useState<TaskDependency[]>([]);
  const [depTargetId, setDepTargetId] = useState("");
  const [depType, setDepType] = useState<DependencyType>("BLOCKS");
  const [subtaskKey, setSubtaskKey] = useState("");
  const [subtaskTitle, setSubtaskTitle] = useState("");

  const [comments, setComments] = useState<TaskComment[]>([]);
  const [commentBody, setCommentBody] = useState("");
  const [watchers, setWatchers] = useState<TaskWatcher[]>([]);
  const [attachments, setAttachments] = useState<TaskAttachment[]>([]);
  const [activityLogs, setActivityLogs] = useState<TaskActivityLog[]>([]);

  const [saving, setSaving] = useState(false);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);

  const hydrateFields = useCallback((t: Task) => {
    setTitle(t.title || "");
    setDescription(t.description || "");
    setStatus(t.status || "TODO");
    setPriority(t.priority || "MEDIUM");
    setTaskType(t.taskType || "TASK");
    setAssigneeId(t.assigneeId || "");
    setSprintId(t.sprintId || "");
    setMilestoneId(t.milestoneId || "");
    setParentTaskId(t.parentTaskId || "");
    setStartDate(t.startDate ? t.startDate.slice(0, 10) : "");
    setDueDate(t.dueDate ? t.dueDate.slice(0, 10) : "");
    setStoryPoints(t.storyPoints != null ? String(t.storyPoints) : "");
    setEstimatedHours(t.estimatedHours != null ? String(t.estimatedHours) : "");
    setLoggedHours(t.loggedHours != null ? String(t.loggedHours) : "");
    setSelectedLabelIds((t.labels || []).map((l) => l.id));
    setErrorMsg(null);
  }, []);

  const collabSeqRef = React.useRef(0);
  const lastHydratedTaskIdRef = React.useRef<string | null>(null);

  const loadCollaboration = useCallback(async (taskId: string) => {
    const seq = ++collabSeqRef.current;
    const [depsRes, commentsRes, watchersRes, attachRes, actRes] = await Promise.allSettled([
      apiClient.listTaskDependencies<TaskDependency[]>(taskId),
      apiClient.listTaskComments<TaskComment[]>(taskId),
      apiClient.listTaskWatchers<TaskWatcher[]>(taskId),
      apiClient.listTaskAttachments<TaskAttachment[]>(taskId),
      apiClient.listTaskActivity<TaskActivityLog[]>(taskId),
    ]);
    if (seq !== collabSeqRef.current) return;
    setDependencies(depsRes.status === "fulfilled" && Array.isArray(depsRes.value) ? depsRes.value : []);
    setComments(commentsRes.status === "fulfilled" && Array.isArray(commentsRes.value) ? commentsRes.value : []);
    setWatchers(watchersRes.status === "fulfilled" && Array.isArray(watchersRes.value) ? watchersRes.value : []);
    setAttachments(attachRes.status === "fulfilled" && Array.isArray(attachRes.value) ? attachRes.value : []);
    setActivityLogs(actRes.status === "fulfilled" && Array.isArray(actRes.value) ? actRes.value : []);
    const rejected = [depsRes, commentsRes, watchersRes, attachRes, actRes].filter((r) => r.status === "rejected");
    if (rejected.length > 0) {
      setErrorMsg(`Some task collaboration panels failed to load (${rejected.length}/5).`);
    }
  }, []);

  useEffect(() => {
    if (!open || !task) {
      lastHydratedTaskIdRef.current = null;
      return;
    }
    // Only hydrate when opening a different task so live SSE board refreshes do not wipe unsaved edits
    if (lastHydratedTaskIdRef.current !== task.id) {
      lastHydratedTaskIdRef.current = task.id;
      hydrateFields(task);
      void loadCollaboration(task.id);
    }
  }, [open, task, hydrateFields, loadCollaboration]);

  useEffect(() => {
    if (!open) return;
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === "Escape") onClose();
    };
    document.addEventListener("keydown", onKeyDown);
    return () => document.removeEventListener("keydown", onKeyDown);
  }, [open, onClose]);

  if (!open || !task) return null;

  const subtasks = allTasks.filter((item) => item.parentTaskId === task.id);
  const isWatching = Boolean(currentUserId && watchers.some((w) => w.userId === currentUserId));

  const handleSave = async () => {
    if (!title.trim()) {
      setErrorMsg("Title is required.");
      return;
    }
    setSaving(true);
    setErrorMsg(null);
    try {
      const updated = await apiClient.updateTask<Task>(task.id, {
        title: title.trim(),
        description,
        status,
        priority,
        taskType,
        assigneeId: assigneeId || null,
        clearAssignee: !assigneeId && Boolean(task.assigneeId),
        sprintId: sprintId || null,
        clearSprint: !sprintId && Boolean(task.sprintId),
        milestoneId: milestoneId || null,
        clearMilestone: !milestoneId && Boolean(task.milestoneId),
        parentTaskId: parentTaskId || null,
        clearParentTask: !parentTaskId && Boolean(task.parentTaskId),
        startDate: startDate ? new Date(`${startDate}T00:00:00.000Z`).toISOString() : null,
        clearStartDate: !startDate && Boolean(task.startDate),
        dueDate: dueDate ? new Date(`${dueDate}T23:59:59.000Z`).toISOString() : null,
        clearDueDate: !dueDate && Boolean(task.dueDate),
        storyPoints: storyPoints !== "" ? Number(storyPoints) : null,
        clearStoryPoints: storyPoints === "" && task.storyPoints != null,
        estimatedHours: estimatedHours !== "" ? Number(estimatedHours) : null,
        clearEstimatedHours: estimatedHours === "" && task.estimatedHours != null,
        loggedHours: loggedHours !== "" ? Number(loggedHours) : 0,
        labelIds: selectedLabelIds,
        version: task.version,
      });
      onTaskSaved(updated);
      void loadCollaboration(task.id);
    } catch (err: unknown) {
      setErrorMsg(err instanceof Error ? err.message : "Failed to save item");
    } finally {
      setSaving(false);
    }
  };

  const handleDelete = async () => {
    setSaving(true);
    setErrorMsg(null);
    try {
      await apiClient.deleteTask(task.id);
      onTaskDeleted(task.id);
      onClose();
    } catch (err: unknown) {
      setErrorMsg(err instanceof Error ? err.message : "Failed to delete item");
    } finally {
      setSaving(false);
    }
  };

  const handleCreateLabel = async () => {
    if (!newLabelName.trim()) return;
    try {
      const created = await apiClient.createProjectLabel<ProjectLabel>(projectId, {
        name: newLabelName.trim(),
        color: newLabelColor,
      });
      onLabelCreated(created);
      setSelectedLabelIds((prev) => [...prev, created.id]);
      setNewLabelName("");
    } catch (err: unknown) {
      setErrorMsg(err instanceof Error ? err.message : "Failed to create label");
    }
  };

  const handleCreateSubtask = async () => {
    if (!subtaskTitle.trim()) return;
    setSaving(true);
    setErrorMsg(null);
    try {
      const key = (subtaskKey.trim() || `${task.taskKey}-S${subtasks.length + 1}`).toUpperCase();
      const created = await apiClient.post<Task>(`/api/v1/projects/${projectId}/tasks`, {
        taskKey: key,
        title: subtaskTitle.trim(),
        priority: "MEDIUM",
        taskType: "TASK",
        parentTaskId: task.id,
        sprintId: task.sprintId || undefined,
      });
      onSubtaskCreated(created);
      setSubtaskKey("");
      setSubtaskTitle("");
    } catch (err: unknown) {
      setErrorMsg(err instanceof Error ? err.message : "Failed to create sub-item");
    } finally {
      setSaving(false);
    }
  };

  const handleAddDependency = async () => {
    if (!depTargetId) return;
    setErrorMsg(null);
    try {
      const created = await apiClient.addTaskDependency<TaskDependency>(task.id, depTargetId, depType);
      setDependencies((prev) => [...prev, created]);
      setDepTargetId("");
    } catch (err: unknown) {
      setErrorMsg(err instanceof Error ? err.message : "Failed to link dependency");
    }
  };

  const handleDeleteDependency = async (depId: string) => {
    await apiClient.deleteTaskDependency(task.id, depId);
    setDependencies((prev) => prev.filter((d) => d.id !== depId));
  };

  const handlePostComment = async () => {
    if (!commentBody.trim()) return;
    setErrorMsg(null);
    try {
      const added = await apiClient.addTaskComment<TaskComment>(task.id, commentBody.trim());
      setComments((prev) => [...prev, added]);
      setCommentBody("");
      void loadCollaboration(task.id);
    } catch (err: unknown) {
      setErrorMsg(err instanceof Error ? err.message : "Failed to post comment");
    }
  };

  const handleDeleteComment = async (commentId: string) => {
    await apiClient.deleteTaskComment(task.id, commentId);
    setComments((prev) => prev.filter((c) => c.id !== commentId));
  };

  const handleToggleWatcher = async () => {
    try {
      if (isWatching) {
        await apiClient.removeSelfTaskWatcher(task.id);
        setWatchers((prev) => prev.filter((w) => w.userId !== currentUserId));
      } else {
        const added = await apiClient.addTaskWatcher<TaskWatcher>(task.id);
        setWatchers((prev) => [...prev.filter((w) => w.userId !== added.userId), added]);
      }
    } catch (err: unknown) {
      setErrorMsg(err instanceof Error ? err.message : "Failed to update watcher");
    }
  };

  const handleFileUpload = async (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    if (!file) return;
    if (file.size > 10 * 1024 * 1024) {
      setErrorMsg("Attachment must be 10MB or smaller.");
      return;
    }
    setErrorMsg(null);
    try {
      const uploaded = await apiClient.uploadTaskAttachment<TaskAttachment>(task.id, file);
      setAttachments((prev) => [uploaded, ...prev]);
      void loadCollaboration(task.id);
    } catch (err: unknown) {
      setErrorMsg(err instanceof Error ? err.message : "Failed to upload file");
    } finally {
      e.target.value = "";
    }
  };

  const handleDownloadAttachment = async (att: TaskAttachment) => {
    const blob = await apiClient.downloadTaskAttachment(task.id, att.id);
    const url = URL.createObjectURL(blob);
    const a = document.createElement("a");
    a.href = url;
    a.download = att.fileName;
    a.click();
    URL.revokeObjectURL(url);
  };

  return (
    <div className="fixed inset-0 z-50 flex justify-end">
      <div className="fixed inset-0 bg-black/70 backdrop-blur-xs" onClick={onClose} />
      <aside className="relative z-50 flex h-full w-full max-w-2xl flex-col border-l border-[#26262C] bg-[#0E0E11] text-zinc-100 shadow-2xl">
        <div className="flex items-center justify-between border-b border-[#1C1C21] px-5 py-3.5">
          <div className="flex items-center gap-2">
            <Badge variant="outline" className="font-mono text-zinc-300">
              {task.taskKey}
            </Badge>
            <Badge variant="secondary">{taskType}</Badge>
            {task.wipWarning && <Badge variant="warning">{task.wipWarning}</Badge>}
          </div>
          <div className="flex items-center gap-2">
            <Button type="button" variant="outline" size="sm" onClick={handleToggleWatcher}>
              <Eye className="mr-1 h-3.5 w-3.5" />
              {isWatching ? `Watching (${watchers.length})` : `Watch (${watchers.length})`}
            </Button>
            <Button type="button" variant="destructive" size="sm" onClick={handleDelete} disabled={saving}>
              <Trash2 className="mr-1 h-3.5 w-3.5" />
              Delete Item
            </Button>
            <button
              type="button"
              onClick={onClose}
              className="rounded p-1 text-zinc-400 hover:bg-zinc-800 hover:text-white"
              aria-label="Close drawer"
            >
              <X className="h-4 w-4" />
            </button>
          </div>
        </div>

        <div className="flex border-b border-[#1C1C21] px-5">
          {(
            [
              ["details", "Details"],
              ["relations", `Sub-items (${subtasks.length}) & Links (${dependencies.length})`],
              ["discussion", `Comments (${comments.length}) & Files (${attachments.length})`],
              ["activity", `Activity (${activityLogs.length})`],
            ] as Array<[DrawerTab, string]>
          ).map(([key, label]) => (
            <button
              key={key}
              type="button"
              onClick={() => setTab(key)}
              className={`border-b-2 px-3 py-2.5 text-xs font-medium transition-colors ${
                tab === key
                  ? "border-zinc-100 text-white"
                  : "border-transparent text-zinc-400 hover:text-zinc-200"
              }`}
            >
              {label}
            </button>
          ))}
        </div>

        <div className="flex-1 overflow-y-auto p-5 space-y-4">
          {errorMsg && (
            <div className="rounded border border-rose-500/40 bg-rose-950/30 px-3 py-2 text-xs text-rose-300">
              {errorMsg}
            </div>
          )}

          {tab === "details" && (
            <div className="space-y-4">
              <div>
                <label className="mb-1 block text-xs text-zinc-400">Title</label>
                <Input value={title} onChange={(e) => setTitle(e.target.value)} />
              </div>

              <div>
                <label className="mb-1 block text-xs text-zinc-400">Description</label>
                <textarea
                  value={description}
                  onChange={(e) => setDescription(e.target.value)}
                  rows={4}
                  className="w-full rounded-md border border-[#26262C] bg-[#09090B] p-2.5 text-xs text-zinc-100 focus:border-zinc-400 focus:outline-none"
                />
              </div>

              <div className="grid grid-cols-3 gap-3">
                <div>
                  <label className="mb-1 block text-xs text-zinc-400">Status</label>
                  <select
                    value={status}
                    onChange={(e) => setStatus(e.target.value as TaskStatus)}
                    className="h-8 w-full rounded-md border border-[#26262C] bg-[#09090B] px-2 text-xs text-zinc-100"
                  >
                    <option value="TODO">To Do</option>
                    <option value="IN_PROGRESS">In Progress</option>
                    <option value="IN_REVIEW">In Review</option>
                    <option value="BLOCKED">Blocked</option>
                    <option value="DONE">Done</option>
                  </select>
                </div>
                <div>
                  <label className="mb-1 block text-xs text-zinc-400">Priority</label>
                  <select
                    value={priority}
                    onChange={(e) => setPriority(e.target.value as TaskPriority)}
                    className="h-8 w-full rounded-md border border-[#26262C] bg-[#09090B] px-2 text-xs text-zinc-100"
                  >
                    <option value="LOW">Low</option>
                    <option value="MEDIUM">Medium</option>
                    <option value="HIGH">High</option>
                    <option value="CRITICAL">Critical</option>
                  </select>
                </div>
                <div>
                  <label className="mb-1 block text-xs text-zinc-400">Type</label>
                  <select
                    value={taskType}
                    onChange={(e) => setTaskType(e.target.value as TaskType)}
                    className="h-8 w-full rounded-md border border-[#26262C] bg-[#09090B] px-2 text-xs text-zinc-100"
                  >
                    <option value="EPIC">Epic</option>
                    <option value="STORY">Story</option>
                    <option value="TASK">Work Item</option>
                    <option value="BUG">Bug</option>
                    <option value="CHORE">Chore</option>
                  </select>
                </div>
              </div>

              <div>
                <label className="mb-1 block text-xs text-zinc-400">Assignee</label>
                <MemberPicker
                  mode="create"
                  membersState={membersState}
                  value={assigneeId}
                  onChange={setAssigneeId}
                  onRetry={onRetryMembers}
                  ariaLabel="Item assignee"
                />
              </div>

              <div className="grid grid-cols-3 gap-3">
                <div>
                  <label className="mb-1 block text-xs text-zinc-400">Sprint</label>
                  <select
                    value={sprintId}
                    onChange={(e) => setSprintId(e.target.value)}
                    className="h-8 w-full rounded-md border border-[#26262C] bg-[#09090B] px-2 text-xs text-zinc-100"
                  >
                    <option value="">Backlog</option>
                    {sprints
                      .filter((s) => s.status !== "COMPLETED" || s.id === task.sprintId)
                      .map((s) => (
                        <option key={s.id} value={s.id}>
                          {s.name} ({s.status})
                        </option>
                      ))}
                  </select>
                </div>
                <div>
                  <label className="mb-1 block text-xs text-zinc-400">Milestone</label>
                  <select
                    value={milestoneId}
                    onChange={(e) => setMilestoneId(e.target.value)}
                    className="h-8 w-full rounded-md border border-[#26262C] bg-[#09090B] px-2 text-xs text-zinc-100"
                  >
                    <option value="">None</option>
                    {milestones.map((m) => (
                      <option key={m.id} value={m.id}>
                        {m.title}
                      </option>
                    ))}
                  </select>
                </div>
                <div>
                  <label className="mb-1 block text-xs text-zinc-400">Parent Item</label>
                  <select
                    value={parentTaskId}
                    onChange={(e) => setParentTaskId(e.target.value)}
                    className="h-8 w-full rounded-md border border-[#26262C] bg-[#09090B] px-2 text-xs text-zinc-100"
                  >
                    <option value="">Top-level</option>
                    {allTasks
                      .filter((t) => t.id !== task.id)
                      .map((t) => (
                        <option key={t.id} value={t.id}>
                          {t.taskKey} — {t.title}
                        </option>
                      ))}
                  </select>
                </div>
              </div>

              <div className="grid grid-cols-2 gap-3 sm:grid-cols-5">
                <div>
                  <label className="mb-1 block text-xs text-zinc-400">Start Date</label>
                  <Input type="date" value={startDate} onChange={(e) => setStartDate(e.target.value)} />
                </div>
                <div>
                  <label className="mb-1 block text-xs text-zinc-400">Due Date</label>
                  <Input type="date" value={dueDate} onChange={(e) => setDueDate(e.target.value)} />
                </div>
                <div>
                  <label className="mb-1 block text-xs text-zinc-400">Story Points</label>
                  <Input
                    type="number"
                    min={0}
                    value={storyPoints}
                    onChange={(e) => setStoryPoints(e.target.value)}
                  />
                </div>
                <div>
                  <label className="mb-1 block text-xs text-zinc-400">Est. Hours</label>
                  <Input
                    type="number"
                    min={0}
                    step="0.5"
                    value={estimatedHours}
                    onChange={(e) => setEstimatedHours(e.target.value)}
                  />
                </div>
                <div>
                  <label className="mb-1 block text-xs text-zinc-400">Logged Hours</label>
                  <Input
                    type="number"
                    min={0}
                    step="0.5"
                    value={loggedHours}
                    onChange={(e) => setLoggedHours(e.target.value)}
                  />
                </div>
              </div>

              <div className="space-y-2 rounded border border-[#1C1C21] bg-[#09090B] p-3">
                <div className="flex items-center gap-1.5 text-xs font-medium text-zinc-300">
                  <Tag className="h-3.5 w-3.5" />
                  Labels
                </div>
                <div className="flex flex-wrap gap-1.5">
                  {labels.map((lbl) => {
                    const active = selectedLabelIds.includes(lbl.id);
                    return (
                      <button
                        key={lbl.id}
                        type="button"
                        onClick={() =>
                          setSelectedLabelIds((prev) =>
                            active ? prev.filter((id) => id !== lbl.id) : [...prev, lbl.id]
                          )
                        }
                        className={`rounded-full border px-2.5 py-0.5 text-[11px] font-mono transition-colors ${
                          active
                            ? "border-white/50 bg-zinc-800 text-white"
                            : "border-[#26262C] bg-[#0E0E11] text-zinc-400"
                        }`}
                      >
                        <span
                          className="mr-1.5 inline-block h-2 w-2 rounded-full"
                          style={{ backgroundColor: lbl.color || "#64748b" }}
                        />
                        {lbl.name}
                      </button>
                    );
                  })}
                </div>
                <div className="flex items-center gap-2 pt-1">
                  <Input
                    value={newLabelName}
                    onChange={(e) => setNewLabelName(e.target.value)}
                    placeholder="New label name..."
                    className="h-7"
                  />
                  <input
                    type="color"
                    value={newLabelColor}
                    onChange={(e) => setNewLabelColor(e.target.value)}
                    className="h-7 w-9 cursor-pointer rounded border border-[#26262C] bg-transparent"
                  />
                  <Button type="button" variant="secondary" size="sm" onClick={handleCreateLabel}>
                    Add Label
                  </Button>
                </div>
              </div>
            </div>
          )}

          {tab === "relations" && (
            <div className="space-y-5">
              <div className="space-y-2">
                <h4 className="flex items-center gap-1.5 text-xs font-semibold text-zinc-200">
                  <GitBranch className="h-3.5 w-3.5" /> Sub-items ({subtasks.length})
                </h4>
                <div className="space-y-1.5">
                  {subtasks.map((st) => (
                    <div
                      key={st.id}
                      className="flex items-center justify-between rounded border border-[#1C1C21] bg-[#09090B] px-3 py-2 text-xs"
                    >
                      <span>
                        <span className="mr-2 font-mono text-zinc-400">{st.taskKey}</span>
                        {st.title}
                      </span>
                      <Badge variant="secondary">{st.status}</Badge>
                    </div>
                  ))}
                  {subtasks.length === 0 && (
                    <p className="text-xs text-zinc-500">No sub-items linked yet.</p>
                  )}
                </div>
                <div className="flex gap-2 pt-1">
                  <Input
                    value={subtaskKey}
                    onChange={(e) => setSubtaskKey(e.target.value)}
                    placeholder="Key (optional)"
                    className="w-28"
                  />
                  <Input
                    value={subtaskTitle}
                    onChange={(e) => setSubtaskTitle(e.target.value)}
                    placeholder="Add child sub-item title..."
                  />
                  <Button type="button" size="sm" onClick={handleCreateSubtask} disabled={saving}>
                    <Plus className="mr-1 h-3 w-3" /> Add Sub-item
                  </Button>
                </div>
              </div>

              <div className="space-y-2 border-t border-[#1C1C21] pt-4">
                <h4 className="flex items-center gap-1.5 text-xs font-semibold text-zinc-200">
                  <Link2 className="h-3.5 w-3.5" /> Dependencies ({dependencies.length})
                </h4>
                <div className="space-y-1.5">
                  {dependencies.map((d) => (
                    <div
                      key={d.id}
                      className="flex items-center justify-between rounded border border-[#1C1C21] bg-[#09090B] px-3 py-2 text-xs"
                    >
                      <span>
                        <span className="font-mono text-zinc-300">{d.sourceTaskKey || d.sourceTaskId}</span>{" "}
                        <Badge variant="outline" className="mx-1">
                          {d.dependencyType}
                        </Badge>{" "}
                        <span className="font-mono text-zinc-300">{d.targetTaskKey || d.targetTaskId}</span>{" "}
                        <span className="text-zinc-400">{d.targetTaskTitle}</span>
                      </span>
                      <button
                        type="button"
                        onClick={() => handleDeleteDependency(d.id)}
                        className="text-zinc-500 hover:text-rose-400"
                        aria-label="Remove dependency"
                      >
                        <Trash2 className="h-3.5 w-3.5" />
                      </button>
                    </div>
                  ))}
                  {dependencies.length === 0 && (
                    <p className="text-xs text-zinc-500">No dependencies linked.</p>
                  )}
                </div>

                <div className="flex flex-wrap gap-2 pt-1">
                  <select
                    value={depType}
                    onChange={(e) => setDepType(e.target.value as DependencyType)}
                    className="h-8 rounded-md border border-[#26262C] bg-[#09090B] px-2 text-xs text-zinc-200"
                  >
                    <option value="BLOCKS">BLOCKS</option>
                    <option value="BLOCKED_BY">BLOCKED_BY</option>
                    <option value="RELATES_TO">RELATES_TO</option>
                    <option value="DUPLICATES">DUPLICATES</option>
                  </select>
                  <select
                    value={depTargetId}
                    onChange={(e) => setDepTargetId(e.target.value)}
                    className="h-8 flex-1 rounded-md border border-[#26262C] bg-[#09090B] px-2 text-xs text-zinc-200"
                  >
                    <option value="">Select target item...</option>
                    {allTasks
                      .filter((t) => t.id !== task.id)
                      .map((t) => (
                        <option key={t.id} value={t.id}>
                          {t.taskKey} — {t.title}
                        </option>
                      ))}
                  </select>
                  <Button type="button" size="sm" onClick={handleAddDependency} disabled={!depTargetId}>
                    Add Dependency
                  </Button>
                </div>
              </div>
            </div>
          )}

          {tab === "discussion" && (
            <div className="space-y-5">
              <div className="space-y-2">
                <h4 className="flex items-center gap-1.5 text-xs font-semibold text-zinc-200">
                  <MessageSquare className="h-3.5 w-3.5" /> Comments & @Mentions
                </h4>
                <div className="space-y-2">
                  {comments.map((c) => (
                    <div key={c.id} className="rounded border border-[#1C1C21] bg-[#09090B] p-3 text-xs">
                      <div className="mb-1 flex items-center justify-between text-[11px] text-zinc-400">
                        <span className="font-medium text-zinc-200">
                          {c.authorName || c.authorId}
                        </span>
                        <div className="flex items-center gap-2">
                          <span>{new Date(c.createdAt).toLocaleString()}</span>
                          <button
                            type="button"
                            onClick={() => handleDeleteComment(c.id)}
                            className="text-zinc-500 hover:text-rose-400"
                          >
                            <Trash2 className="h-3 w-3" />
                          </button>
                        </div>
                      </div>
                      <p className="whitespace-pre-wrap text-zinc-200">{c.body}</p>
                      {c.mentions && c.mentions.length > 0 && (
                        <div className="mt-1.5 flex flex-wrap gap-1">
                          {c.mentions.map((m) => (
                            <Badge key={m} variant="violet">
                              @{m}
                            </Badge>
                          ))}
                        </div>
                      )}
                    </div>
                  ))}
                  {comments.length === 0 && (
                    <p className="text-xs text-zinc-500">No comments yet. Mention teammates with @username.</p>
                  )}
                </div>

                <div className="flex gap-2">
                  <textarea
                    value={commentBody}
                    onChange={(e) => setCommentBody(e.target.value)}
                    rows={2}
                    placeholder="Write a comment (supports @mentions)..."
                    className="flex-1 rounded-md border border-[#26262C] bg-[#09090B] p-2 text-xs text-zinc-100 focus:outline-none"
                  />
                  <Button type="button" size="sm" onClick={handlePostComment} disabled={!commentBody.trim()}>
                    <Send className="mr-1 h-3 w-3" /> Post Comment
                  </Button>
                </div>
              </div>

              <div className="space-y-2 border-t border-[#1C1C21] pt-4">
                <div className="flex items-center justify-between">
                  <h4 className="flex items-center gap-1.5 text-xs font-semibold text-zinc-200">
                    <Paperclip className="h-3.5 w-3.5" /> Attachments ({attachments.length})
                  </h4>
                  <label className="inline-flex cursor-pointer items-center gap-1.5 rounded-md border border-[#27272c] bg-[#16161a] px-2.5 py-1 text-[11px] font-medium text-zinc-200 hover:bg-[#1f1f25]">
                    Upload File
                    <input type="file" className="hidden" onChange={handleFileUpload} />
                  </label>
                </div>
                <div className="space-y-1.5">
                  {attachments.map((att) => (
                    <div
                      key={att.id}
                      className="flex items-center justify-between rounded border border-[#1C1C21] bg-[#09090B] px-3 py-2 text-xs"
                    >
                      <span className="truncate">
                        {att.fileName}{" "}
                        <span className="font-mono text-[10px] text-zinc-500">
                          ({Math.max(1, Math.round(att.sizeBytes / 1024))} KB)
                        </span>
                      </span>
                      <div className="flex items-center gap-2">
                        <button
                          type="button"
                          onClick={() => void handleDownloadAttachment(att)}
                          aria-label={`Download ${att.fileName}`}
                          title="Download attachment"
                          className="text-zinc-400 hover:text-white cursor-pointer"
                        >
                          <Download className="h-3.5 w-3.5" />
                        </button>
                        <button
                          type="button"
                          aria-label={`Delete ${att.fileName}`}
                          title="Delete attachment"
                          onClick={async () => {
                            try {
                              await apiClient.deleteTaskAttachment(task.id, att.id);
                              setAttachments((prev) => prev.filter((a) => a.id !== att.id));
                            } catch (err) {
                              console.warn("Failed to delete attachment:", err);
                              setErrorMsg(
                                err instanceof Error ? err.message : "Failed to delete attachment.",
                              );
                            }
                          }}
                          className="text-zinc-500 hover:text-rose-400 cursor-pointer"
                        >
                          <Trash2 className="h-3.5 w-3.5" />
                        </button>
                      </div>
                    </div>
                  ))}
                  {attachments.length === 0 && (
                    <p className="text-xs text-zinc-500">No files attached (max 10 MB per file).</p>
                  )}
                </div>
              </div>
            </div>
          )}

          {tab === "activity" && (
            <div className="space-y-2">
              <h4 className="flex items-center gap-1.5 text-xs font-semibold text-zinc-200">
                <Activity className="h-3.5 w-3.5" /> Activity Timeline
              </h4>
              {activityLogs.map((log) => (
                <div key={log.id} className="rounded border border-[#1C1C21] bg-[#09090B] px-3 py-2 text-xs">
                  <div className="flex items-center justify-between text-[11px] text-zinc-400">
                    <span className="font-medium text-zinc-200">
                      {log.actorName || log.actorId} — {log.action}
                    </span>
                    <span>{new Date(log.createdAt).toLocaleString()}</span>
                  </div>
                  {(log.fieldName || log.newValue || log.oldValue) && (
                    <p className="mt-1 font-mono text-[11px] text-zinc-400">
                      {log.fieldName}: {log.oldValue || "∅"} → {log.newValue || "∅"}
                    </p>
                  )}
                </div>
              ))}
              {activityLogs.length === 0 && (
                <p className="text-xs text-zinc-500">No recorded changes yet.</p>
              )}
            </div>
          )}
        </div>

        {tab === "details" && (
          <div className="flex items-center justify-end gap-2 border-t border-[#1C1C21] px-5 py-3">
            <Button type="button" variant="ghost" onClick={onClose}>
              Cancel
            </Button>
            <Button type="button" onClick={handleSave} disabled={saving}>
              {saving ? "Saving..." : "Save Changes"}
            </Button>
          </div>
        )}
      </aside>
    </div>
  );
}
