import type {
  AssignableMember,
  AssignableMembersResponse,
  Project,
  Task,
} from "@/types";

export type MembersLoadStatus = "idle" | "loading" | "ready" | "empty" | "error";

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
  createPayload: { name: string; key: string; description?: string; workspaceId?: string };
  selectedRepo?: { id: string; fullName?: string; name?: string } | null;
  createProject: (payload: { name: string; key: string; description?: string; workspaceId?: string }) => Promise<any>;
  linkRepository: (projectId: string, repositoryId: string, repositoryName: string) => Promise<any>;
  formatError?: (err: unknown, fallback: string) => string;
}): Promise<CreateProjectOutcome> {
  const { createPayload, selectedRepo, createProject, linkRepository, formatError } = params;
  const errFmt = formatError || ((e: unknown, fb: string) => (e instanceof Error && e.message ? e.message : fb));

  let createdRaw: any;
  try {
    createdRaw = await createProject(createPayload);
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
    const linkRes = await linkRepository(baseProject.id, selectedRepo.id, repoDisplay);
    const confirmedName = linkRes?.repositoryName || repoDisplay;
    return {
      stage: "completed",
      project: { ...baseProject, repositoryName: confirmedName },
      pendingLink: null,
      errorMessage: null,
      notificationMessage: `Project ${baseProject.key} created and linked to ${confirmedName}.`,
    };
  } catch (err: any) {
    if (err?.status === 409) {
      return {
        stage: "completed",
        project: { ...baseProject, repositoryName: repoDisplay },
        pendingLink: null,
        errorMessage: null,
        notificationMessage: `Project ${baseProject.key} created and linked to ${repoDisplay}.`,
      };
    }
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
        errorMessage: `Project ${baseProject.key} was created, but linking repository ${repoDisplay} failed: ${linkErr}`,
      },
      errorMessage: `Project ${baseProject.key} was created, but linking repository ${repoDisplay} failed: ${linkErr}`,
      notificationMessage: null,
    };
  }
}

export async function executeProjectLinkRetry(params: {
  pendingLink: PendingRepositoryLinkState;
  linkRepository: (projectId: string, repositoryId: string, repositoryName: string) => Promise<any>;
  formatError?: (err: unknown, fallback: string) => string;
}): Promise<{
  ok: boolean;
  repositoryName?: string;
  pendingLink: PendingRepositoryLinkState | null;
  errorMessage?: string;
}> {
  const { pendingLink, linkRepository, formatError } = params;
  const errFmt = formatError || ((e: unknown, fb: string) => (e instanceof Error && e.message ? e.message : fb));
  try {
    const res = await linkRepository(
      pendingLink.projectId,
      pendingLink.repositoryId,
      pendingLink.repositoryName
    );
    return {
      ok: true,
      repositoryName: res?.repositoryName || pendingLink.repositoryName,
      pendingLink: null,
    };
  } catch (err: any) {
    if (err?.status === 409) {
      return {
        ok: true,
        repositoryName: pendingLink.repositoryName,
        pendingLink: null,
      };
    }
    const msg = errFmt(err, `Failed to link repository ${pendingLink.repositoryName}.`);
    const nextPending: PendingRepositoryLinkState = {
      ...pendingLink,
      errorMessage: `Repository ${pendingLink.repositoryName} still failed to link to ${pendingLink.projectKey}: ${msg}`,
    };
    return {
      ok: false,
      pendingLink: nextPending,
      errorMessage: nextPending.errorMessage,
    };
  }
}
