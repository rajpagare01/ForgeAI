import type {
  AssignableMember,
  AssignableMembersResponse,
  Project,
  Task,
  TaskSearchParams,
  TaskStatus,
} from "@/types";

import { generateClientIdempotencyKey } from "@/lib/sprint-planner-helpers";

export type MembersLoadStatus = "idle" | "loading" | "ready" | "empty" | "error";
export type SectionLoadStatus = "idle" | "loading" | "ready" | "empty" | "error";

export interface BoardSectionLoadState<T> {
  status: SectionLoadStatus;
  workspaceId: string | null;
  projectId: string | null;
  items: T[];
  errorMessage: string | null;
  requestSeq: number;
}

export function createInitialSectionState<T>(
  workspaceId: string | null = null,
  projectId: string | null = null
): BoardSectionLoadState<T> {
  return {
    status: "idle",
    workspaceId,
    projectId,
    items: [],
    errorMessage: null,
    requestSeq: 0,
  };
}

export async function executeWorkspaceScopedSectionLoad<T>(params: {
  workspaceId: string;
  projectId: string;
  requestSeq: number;
  fetcher: (projectId: string) => Promise<T[]>;
  isCurrentRequest: (workspaceId: string, projectId: string, requestSeq: number) => boolean;
  mapItems?: (raw: T[]) => T[];
  onErrorFormat?: (err: unknown) => string;
  fallbackError?: string;
}): Promise<
  | { ignored: true }
  | { ignored: false; state: BoardSectionLoadState<T> }
> {
  const {
    workspaceId,
    projectId,
    requestSeq,
    fetcher,
    isCurrentRequest,
    mapItems,
    onErrorFormat,
    fallbackError,
  } = params;
  try {
    const raw = await fetcher(projectId);
    if (!isCurrentRequest(workspaceId, projectId, requestSeq)) {
      return { ignored: true };
    }
    const rawList = Array.isArray(raw) ? raw : [];
    const items = mapItems ? mapItems(rawList) : rawList;
    return {
      ignored: false,
      state: {
        status: items.length === 0 ? "empty" : "ready",
        workspaceId,
        projectId,
        items,
        errorMessage: null,
        requestSeq,
      },
    };
  } catch (err) {
    if (!isCurrentRequest(workspaceId, projectId, requestSeq)) {
      return { ignored: true };
    }
    const msg = onErrorFormat
      ? onErrorFormat(err)
      : err instanceof Error && err.message
      ? err.message
      : fallbackError || "Request failed";
    return {
      ignored: false,
      state: {
        status: "error",
        workspaceId,
        projectId,
        items: [],
        errorMessage: msg || fallbackError || "Request failed",
        requestSeq,
      },
    };
  }
}

export interface AssignableMembersLoadState {
  status: MembersLoadStatus;
  workspaceId: string | null;
  projectId: string | null;
  canAssign: boolean;
  canCreateTasks: boolean;
  members: AssignableMember[];
  errorMessage: string | null;
  requestSeq: number;
}

export interface ProjectRequirementSummary {
  id: string;
  projectId?: string;
  identifier: string;
  title: string;
  description?: string;
  status: string;
  linkedTaskCount: number;
}

export interface PendingRepositoryLinkState {
  projectId: string;
  projectName: string;
  projectKey: string;
  repositoryId: string;
  repositoryName: string;
  errorMessage: string;
  idempotencyKey?: string;
}

export function createInitialMembersState(
  workspaceId: string | null = null,
  projectId: string | null = null
): AssignableMembersLoadState {
  return {
    status: "idle",
    workspaceId,
    projectId,
    canAssign: false,
    canCreateTasks: false,
    members: [],
    errorMessage: null,
    requestSeq: 0,
  };
}

export function resolveTaskAssigneeLabel(
  task: Pick<Task, "assigneeId" | "assigneeName">,
  members: AssignableMember[] = []
): string {
  const persistedName = typeof task.assigneeName === "string" ? task.assigneeName.trim() : "";
  if (persistedName && persistedName.toLowerCase() !== "assignee") {
    return persistedName;
  }
  if (task.assigneeId) {
    const matched = members.find((m) => m.userId === task.assigneeId);
    if (matched?.displayName) {
      return matched.displayName;
    }
    return "Assigned teammate";
  }
  return "Unassigned";
}

export function formatMemberOptionLabel(member: AssignableMember): string {
  const roleParts = [member.role, member.teamRole].filter(Boolean);
  return roleParts.length > 0
    ? `${member.displayName} (${roleParts.join(" · ")})`
    : member.displayName;
}

export function filterProjectRequirements(
  requirements: any[],
  projectId: string | null,
  tasks: Task[] = []
): ProjectRequirementSummary[] {
  if (!Array.isArray(requirements) || !projectId) {
    return [];
  }
  const countsByReqId = new Map<string, number>();
  const countsByReqKey = new Map<string, number>();
  for (const t of tasks || []) {
    if (t.projectId && t.projectId !== projectId) continue;
    if (t.requirementId) {
      countsByReqId.set(t.requirementId, (countsByReqId.get(t.requirementId) || 0) + 1);
    }
    if (t.requirementKey) {
      const normKey = t.requirementKey.toUpperCase();
      countsByReqKey.set(normKey, (countsByReqKey.get(normKey) || 0) + 1);
    }
  }

  return requirements
    .filter((r) => r && (!r.projectId || r.projectId === projectId))
    .map((r) => {
      const id = String(r.id || "");
      const identifier = String(r.identifier || r.reqKey || "REQ");
      const title = String(r.title || "Untitled requirement");
      const linkedById = id ? countsByReqId.get(id) || 0 : 0;
      const linkedByKey = countsByReqKey.get(identifier.toUpperCase()) || 0;
      return {
        id,
        projectId: r.projectId,
        identifier,
        title,
        description: r.description || "",
        status: r.status || "DRAFT",
        linkedTaskCount: Math.max(linkedById, linkedByKey),
      };
    });
}

export async function executeWorkspaceScopedMembersLoad(params: {
  workspaceId: string;
  projectId: string;
  requestSeq: number;
  fetcher: (projectId: string) => Promise<AssignableMembersResponse>;
  isCurrentRequest: (workspaceId: string, projectId: string, requestSeq: number) => boolean;
  onErrorFormat?: (err: unknown) => string;
}): Promise<
  | { ignored: true }
  | { ignored: false; state: AssignableMembersLoadState }
> {
  const { workspaceId, projectId, requestSeq, fetcher, isCurrentRequest, onErrorFormat } = params;
  try {
    const res = await fetcher(projectId);
    if (!isCurrentRequest(workspaceId, projectId, requestSeq)) {
      return { ignored: true };
    }
    const members = Array.isArray(res?.members) ? res.members : [];
    return {
      ignored: false,
      state: {
        status: members.length === 0 ? "empty" : "ready",
        workspaceId,
        projectId,
        canAssign: Boolean(res?.canAssign),
        canCreateTasks: res?.canCreateTasks !== false,
        members,
        errorMessage: null,
        requestSeq,
      },
    };
  } catch (err) {
    if (!isCurrentRequest(workspaceId, projectId, requestSeq)) {
      return { ignored: true };
    }
    const msg = onErrorFormat
      ? onErrorFormat(err)
      : err instanceof Error && err.message
      ? err.message
      : "Could not load teammates";
    return {
      ignored: false,
      state: {
        status: "error",
        workspaceId,
        projectId,
        canAssign: false,
        canCreateTasks: true,
        members: [],
        errorMessage: msg || "Could not load teammates",
        requestSeq,
      },
    };
  }
}

export interface CreateProjectOutcome {
  stage: "completed" | "link_failed" | "create_failed";
  project: Project | null;
  pendingLink: PendingRepositoryLinkState | null;
  errorMessage: string | null;
  notificationMessage: string | null;
}

export async function executeProjectCreateWithOptionalLink(params: {
  createPayload: { name: string; key: string; description?: string; workspaceId?: string; teamId?: string | null };
  selectedRepo?: { id: string; fullName?: string; name?: string } | null;
  createIdempotencyKey?: string;
  linkIdempotencyKey?: string;
  createProject: (
    payload: { name: string; key: string; description?: string; workspaceId?: string; teamId?: string | null },
    idempotencyKey?: string
  ) => Promise<any>;
  linkRepository: (
    projectId: string,
    repositoryId: string,
    repositoryName: string,
    idempotencyKey?: string
  ) => Promise<any>;
  formatError?: (err: unknown, fallback: string) => string;
}): Promise<CreateProjectOutcome> {
  const {
    createPayload,
    selectedRepo,
    createIdempotencyKey,
    linkIdempotencyKey,
    createProject,
    linkRepository,
    formatError,
  } = params;
  const errFmt = formatError || ((e: unknown, fb: string) => (e instanceof Error && e.message ? e.message : fb));
  const resolvedCreateKey = createIdempotencyKey || generateClientIdempotencyKey("proj");
  const resolvedLinkKey = linkIdempotencyKey || generateClientIdempotencyKey("repolink");

  let createdRaw: any;
  try {
    createdRaw = await createProject(createPayload, resolvedCreateKey);
  } catch (err) {
    return {
      stage: "create_failed",
      project: null,
      pendingLink: null,
      errorMessage: errFmt(err, "Failed to create project."),
      notificationMessage: null,
    };
  }

  const baseProject: Project = {
    id: createdRaw.id,
    organizationId: createdRaw.organizationId,
    workspaceId: createdRaw.workspaceId,
    teamId: createdRaw.teamId ?? null,
    key: createdRaw.key,
    name: createdRaw.name,
    description: createdRaw.description || "",
    repositoryName: null,
    repositoryUrl: null,
    requirementCount: createdRaw.requirementCount ?? 0,
    taskCount: createdRaw.taskCount ?? 0,
    healthScore: createdRaw.healthScore ?? null,
    updatedAt: createdRaw.updatedAt || createdRaw.createdAt || "",
  };

  if (!selectedRepo?.id) {
    return {
      stage: "completed",
      project: baseProject,
      pendingLink: null,
      errorMessage: null,
      notificationMessage: `Project ${baseProject.key} created.`,
    };
  }

  const repoDisplay = selectedRepo.fullName || selectedRepo.name || selectedRepo.id;
  try {
    const linkRes = await linkRepository(baseProject.id, selectedRepo.id, repoDisplay, resolvedLinkKey);
    const confirmedName = linkRes?.repositoryName || repoDisplay;
    return {
      stage: "completed",
      project: { ...baseProject, repositoryName: confirmedName },
      pendingLink: null,
      errorMessage: null,
      notificationMessage: `Project ${baseProject.key} created and linked to ${confirmedName}.`,
    };
  } catch (err: any) {
    const linkErr = errFmt(err, `Failed to link repository ${repoDisplay}.`);
    return {
      stage: "link_failed",
      project: baseProject,
      pendingLink: {
        projectId: baseProject.id,
        projectName: baseProject.name,
        projectKey: baseProject.key,
        repositoryId: selectedRepo.id,
        repositoryName: repoDisplay,
        idempotencyKey: resolvedLinkKey,
        errorMessage: `Project ${baseProject.key} was created, but linking repository ${repoDisplay} failed: ${linkErr}`,
      },
      errorMessage: `Project ${baseProject.key} was created, but linking repository ${repoDisplay} failed: ${linkErr}`,
      notificationMessage: null,
    };
  }
}

export async function executeProjectLinkRetry(params: {
  pendingLink: PendingRepositoryLinkState;
  linkRepository: (
    projectId: string,
    repositoryId: string,
    repositoryName: string,
    idempotencyKey?: string
  ) => Promise<any>;
  formatError?: (err: unknown, fallback: string) => string;
}): Promise<{
  ok: boolean;
  repositoryName?: string;
  pendingLink: PendingRepositoryLinkState | null;
  errorMessage?: string;
}> {
  const { pendingLink, linkRepository, formatError } = params;
  const errFmt = formatError || ((e: unknown, fb: string) => (e instanceof Error && e.message ? e.message : fb));
  const retryKey = pendingLink.idempotencyKey || generateClientIdempotencyKey("repolink");
  try {
    const res = await linkRepository(
      pendingLink.projectId,
      pendingLink.repositoryId,
      pendingLink.repositoryName,
      retryKey
    );
    return {
      ok: true,
      repositoryName: res?.repositoryName || pendingLink.repositoryName,
      pendingLink: null,
    };
  } catch (err: any) {
    const msg = errFmt(err, `Failed to link repository ${pendingLink.repositoryName}.`);
    const nextPending: PendingRepositoryLinkState = {
      ...pendingLink,
      idempotencyKey: retryKey,
      errorMessage: `Repository ${pendingLink.repositoryName} still failed to link to ${pendingLink.projectKey}: ${msg}`,
    };
    return {
      ok: false,
      pendingLink: nextPending,
      errorMessage: nextPending.errorMessage,
    };
  }
}

/**
 * Resolves the active task-creation requirement selection across board refreshes
 * without ever overwriting an explicit "No linked requirement (Standalone)" ("") selection.
 */
export function resolveBoardRequirementSelectionAfterRefresh(
  prevSelection: string,
  loadedRequirements: Array<{ id?: string }>,
  hasExplicitSelection: boolean
): string {
  const reqs = Array.isArray(loadedRequirements) ? loadedRequirements : [];
  if (hasExplicitSelection && prevSelection === "") {
    return "";
  }
  if (prevSelection && reqs.some((r) => r?.id === prevSelection)) {
    return prevSelection;
  }
  if (!hasExplicitSelection && reqs.length > 0 && reqs[0]?.id) {
    return String(reqs[0].id);
  }
  return "";
}

export function buildTaskSearchQuery(params: TaskSearchParams = {}): string {
  const qs = new URLSearchParams();
  if (params.q && params.q.trim()) qs.set("q", params.q.trim());
  if (params.status) qs.set("status", params.status);
  if (params.priority) qs.set("priority", params.priority);
  if (params.taskType) qs.set("taskType", params.taskType);
  if (params.assigneeId) qs.set("assigneeId", params.assigneeId);
  if (params.labelId) qs.set("labelId", params.labelId);
  if (params.backlogOnly) {
    qs.set("backlogOnly", "true");
  } else if (params.sprintId) {
    qs.set("sprintId", params.sprintId);
  }
  if (params.milestoneId) qs.set("milestoneId", params.milestoneId);
  if (params.parentTaskId) qs.set("parentTaskId", params.parentTaskId);
  if (params.overdue) qs.set("overdue", "true");
  if (params.sortBy) qs.set("sortBy", params.sortBy);
  if (params.sortDir) qs.set("sortDir", params.sortDir);
  if (typeof params.page === "number") qs.set("page", String(params.page));
  if (typeof params.size === "number") qs.set("size", String(params.size));
  return qs.toString();
}

export function filterAndSortBoardTasks(
  tasks: Task[],
  filters: TaskSearchParams = {},
  nowMs: number = Date.now()
): Task[] {
  const q = filters.q?.trim().toLowerCase() || "";
  const filtered = (Array.isArray(tasks) ? tasks : []).filter((task) => {
    if (q) {
      const hay = `${task.taskKey || ""} ${task.title || ""} ${task.description || ""}`.toLowerCase();
      if (!hay.includes(q)) return false;
    }
    if (filters.status && task.status !== filters.status) return false;
    if (filters.priority && task.priority !== filters.priority) return false;
    if (filters.taskType && (task.taskType || "TASK") !== filters.taskType) return false;
    if (filters.assigneeId && task.assigneeId !== filters.assigneeId) return false;
    if (filters.labelId && !(task.labels || []).some((l) => l.id === filters.labelId)) return false;
    if (filters.backlogOnly) {
      if (task.sprintId) return false;
    } else if (filters.sprintId && task.sprintId !== filters.sprintId) {
      return false;
    }
    if (filters.milestoneId && task.milestoneId !== filters.milestoneId) return false;
    if (filters.parentTaskId && task.parentTaskId !== filters.parentTaskId) return false;
    if (filters.overdue) {
      if (!task.dueDate || task.status === "DONE") return false;
      if (Date.parse(task.dueDate) >= nowMs) return false;
    }
    return true;
  });

  const dir = filters.sortDir === "desc" ? -1 : 1;
  const sortBy = filters.sortBy || "boardRank";
  return [...filtered].sort((a, b) => {
    if (sortBy === "dueDate") {
      const da = a.dueDate ? Date.parse(a.dueDate) : Number.MAX_SAFE_INTEGER;
      const db = b.dueDate ? Date.parse(b.dueDate) : Number.MAX_SAFE_INTEGER;
      return (da - db) * dir;
    }
    if (sortBy === "storyPoints") {
      return ((a.storyPoints ?? 0) - (b.storyPoints ?? 0)) * dir;
    }
    if (sortBy === "priority") {
      const rank: Record<string, number> = { CRITICAL: 4, HIGH: 3, MEDIUM: 2, LOW: 1 };
      return ((rank[a.priority] || 0) - (rank[b.priority] || 0)) * dir;
    }
    if (sortBy === "taskKey") {
      return (a.taskKey || "").localeCompare(b.taskKey || "") * dir;
    }
    const rankCmp = (a.boardRank || "m").localeCompare(b.boardRank || "m") * dir;
    if (rankCmp !== 0) return rankCmp;
    return (a.createdAt || "").localeCompare(b.createdAt || "");
  });
}

export function computeSprintRolloverState(
  tasks: Task[],
  completingSprintId: string,
  nextSprintId?: string | null
): { updatedTasks: Task[]; rolledOverCount: number } {
  let rolledOverCount = 0;
  const targetSprint = nextSprintId || null;
  const updatedTasks = (Array.isArray(tasks) ? tasks : []).map((t) => {
    if (t.sprintId === completingSprintId && t.status !== "DONE") {
      rolledOverCount++;
      return { ...t, sprintId: targetSprint };
    }
    return t;
  });
  return { updatedTasks, rolledOverCount };
}

export function applyTaskPatchOptimistic(
  tasks: Task[],
  taskId: string,
  patch: Partial<Task>
): Task[] {
  return (Array.isArray(tasks) ? tasks : []).map((t) =>
    t.id === taskId ? { ...t, ...patch } : t
  );
}

export function buildReorderPayload(
  columnTasks: Task[],
  movedTaskId: string,
  targetStatus: TaskStatus,
  insertIndex: number
): { status: TaskStatus; previousTaskId?: string; nextTaskId?: string } {
  const siblings = columnTasks.filter((t) => t.id !== movedTaskId);
  const clamped = Math.max(0, Math.min(insertIndex, siblings.length));
  const previousTaskId = clamped > 0 ? siblings[clamped - 1]?.id : undefined;
  const nextTaskId = clamped < siblings.length ? siblings[clamped]?.id : undefined;
  return { status: targetStatus, previousTaskId, nextTaskId };
}
