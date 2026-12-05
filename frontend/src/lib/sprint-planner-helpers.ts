import type { TaskPriority } from "@/types";

export interface GeneratedBacklogRawDraft {
  project_key: string;
  requirements: Array<{ identifier: string; title: string; description: string }>;
  tasks: Array<{
    task_key: string;
    requirement_identifier?: string | null;
    title: string;
    description: string;
    priority: string;
    target_files?: string[];
  }>;
  used_fallback?: boolean;
}

export type DraftItemStatus = "pending" | "saved" | "failed" | "skipped";

export interface DraftRequirementItem {
  draftKey: string;
  originalIdentifier: string;
  identifier: string;
  attemptedTargetIdentifier?: string;
  title: string;
  description: string;
  status: DraftItemStatus;
  savedId?: string;
  savedIdentifier?: string;
  idempotencyKey: string;
  errorMessage?: string | null;
}

export interface DraftTaskItem {
  draftKey: string;
  taskKey: string;
  attemptedTaskKey?: string;
  title: string;
  description: string;
  priority: TaskPriority;
  originalRequirementIdentifier: string;
  targetRequirementRef: string;
  /** Explicit binding to a draft requirement when unambiguous or chosen by user */
  targetDraftReqKey?: string | null;
  /** Standalone tasks are only created when explicitly opted in by the user */
  explicitStandalone: boolean;
  status: DraftItemStatus;
  savedId?: string;
  savedTaskKey?: string;
  resolvedRequirementId?: string | null;
  resolvedRequirementLabel?: string | null;
  idempotencyKey: string;
  errorMessage?: string | null;
}

export interface BacklogImportDraft {
  workspaceId?: string | null;
  projectId?: string | null;
  projectKey: string;
  requirements: DraftRequirementItem[];
  tasks: DraftTaskItem[];
  usedFallback?: boolean;
}

export interface BacklogImportCounts {
  requirementsTotal: number;
  requirementsSaved: number;
  requirementsFailed: number;
  tasksTotal: number;
  tasksSaved: number;
  tasksFailed: number;
  tasksSkipped: number;
}

export interface BacklogImportOutcome {
  workspaceId?: string | null;
  projectId?: string | null;
  draft: BacklogImportDraft;
  counts: BacklogImportCounts;
  allConfirmedSaved: boolean;
  anySaved: boolean;
  cancelled?: boolean;
  summaryMessage: string;
  bannerTone: "success" | "warning" | "error";
  shouldCloseModal: boolean;
}

export function generateClientIdempotencyKey(prefix = "forgeai"): string {
  if (typeof globalThis !== "undefined" && globalThis.crypto?.randomUUID) {
    return `${prefix}-${globalThis.crypto.randomUUID()}`;
  }
  return `${prefix}-${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 10)}`;
}

function normalizeIdentifier(raw?: string | null): string {
  return typeof raw === "string" ? raw.trim().toUpperCase() : "";
}

function normalizePriority(raw?: string | null): TaskPriority {
  const upper = typeof raw === "string" ? raw.trim().toUpperCase() : "MEDIUM";
  if (upper === "CRITICAL" || upper === "HIGH" || upper === "MEDIUM" || upper === "LOW") {
    return upper;
  }
  return "MEDIUM";
}

export function initializeBacklogImportDraft(
  rawDraft: GeneratedBacklogRawDraft,
  keyGenerator: (prefix: string, index: number) => string = (prefix, idx) =>
    generateClientIdempotencyKey(`${prefix}-${idx}`),
  scope?: { workspaceId?: string | null; projectId?: string | null }
): BacklogImportDraft {
  const rawReqs = Array.isArray(rawDraft?.requirements) ? rawDraft.requirements : [];
  const rawTasks = Array.isArray(rawDraft?.tasks) ? rawDraft.tasks : [];

  const requirements: DraftRequirementItem[] = rawReqs.map((r, idx) => {
    const normId = normalizeIdentifier(r?.identifier);
    return {
      draftKey: `draft-req-${idx}`,
      originalIdentifier: normId,
      identifier: normId,
      title: String(r?.title || "").trim(),
      description: String(r?.description || "").trim(),
      status: "pending",
      idempotencyKey: keyGenerator("req", idx),
      errorMessage: null,
    };
  });

  const draftMatchesByIdentifier = new Map<string, DraftRequirementItem[]>();
  for (const req of requirements) {
    if (!req.originalIdentifier) continue;
    const bucket = draftMatchesByIdentifier.get(req.originalIdentifier) || [];
    bucket.push(req);
    draftMatchesByIdentifier.set(req.originalIdentifier, bucket);
  }

  const tasks: DraftTaskItem[] = rawTasks.map((t, idx) => {
    const origReqId = normalizeIdentifier(t?.requirement_identifier);
    const matchingDrafts = origReqId ? draftMatchesByIdentifier.get(origReqId) || [] : [];
    const unambiguousDraftKey = matchingDrafts.length === 1 ? matchingDrafts[0].draftKey : null;
    return {
      draftKey: `draft-task-${idx}`,
      taskKey: normalizeIdentifier(t?.task_key),
      title: String(t?.title || "").trim(),
      description: String(t?.description || "").trim(),
      priority: normalizePriority(t?.priority),
      originalRequirementIdentifier: origReqId,
      targetRequirementRef: origReqId,
      targetDraftReqKey: unambiguousDraftKey,
      explicitStandalone: false,
      status: "pending",
      idempotencyKey: keyGenerator("task", idx),
      errorMessage: null,
    };
  });

  return {
    workspaceId: scope?.workspaceId ?? null,
    projectId: scope?.projectId ?? null,
    projectKey: normalizeIdentifier(rawDraft?.project_key || "TASK"),
    requirements,
    tasks,
    usedFallback: Boolean(rawDraft?.used_fallback),
  };
}

export type RequirementResolutionResult =
  | { kind: "standalone"; requirementId: undefined; label: string }
  | { kind: "linked"; requirementId: string; label: string }
  | { kind: "blocked"; reason: string };

/**
 * Resolves a draft task's target requirement strictly against its explicit binding,
 * draft requirement key, or exact non-ambiguous requirement identifier.
 * Never falls back to an unrelated requirement (e.g. Object.values(reqIdMap)[0]).
 */
export function resolveTargetRequirementForTask(
  task: DraftTaskItem,
  draftRequirements: DraftRequirementItem[],
  existingBoardRequirements: Array<{ id: string; identifier: string; title?: string }> = []
): RequirementResolutionResult {
  if (task.explicitStandalone) {
    return { kind: "standalone", requirementId: undefined, label: "Standalone (Explicit)" };
  }

  if (task.targetDraftReqKey) {
    const bound = draftRequirements.find((r) => r.draftKey === task.targetDraftReqKey);
    if (!bound) {
      return {
        kind: "blocked",
        reason: `Target requirement '${task.targetRequirementRef || task.originalRequirementIdentifier || "unknown"}' is missing from the draft.`,
      };
    }
    if (bound.status === "saved" && bound.savedId) {
      return {
        kind: "linked",
        requirementId: bound.savedId,
        label: bound.savedIdentifier || bound.identifier,
      };
    }
    if (bound.status === "failed") {
      return {
        kind: "blocked",
        reason: `Target requirement '${bound.identifier || bound.originalIdentifier}' failed to save${bound.errorMessage ? `: ${bound.errorMessage}` : ""}.`,
      };
    }
    return {
      kind: "blocked",
      reason: `Target requirement '${bound.identifier || bound.originalIdentifier}' was not saved (${bound.status}).`,
    };
  }

  const ref = normalizeIdentifier(task.targetRequirementRef);
  if (!ref) {
    return {
      kind: "blocked",
      reason: "Missing target requirement identifier. Select a requirement or explicitly mark this task as Standalone.",
    };
  }

  const currentOrSavedMatches = draftRequirements.filter((r) => {
    const candidates = new Set(
      [normalizeIdentifier(r.identifier), normalizeIdentifier(r.savedIdentifier)].filter(Boolean)
    );
    return candidates.has(ref);
  });

  const draftMatches =
    currentOrSavedMatches.length > 0
      ? currentOrSavedMatches
      : draftRequirements.filter((r) => normalizeIdentifier(r.originalIdentifier) === ref);

  if (draftMatches.length > 1) {
    return {
      kind: "blocked",
      reason: `Ambiguous requirement reference '${ref}' matches multiple draft requirements. Choose the exact requirement in preview.`,
    };
  }

  if (draftMatches.length === 1) {
    const matched = draftMatches[0];
    if (matched.status === "saved" && matched.savedId) {
      return {
        kind: "linked",
        requirementId: matched.savedId,
        label: matched.savedIdentifier || matched.identifier,
      };
    }
    if (matched.status === "failed") {
      return {
        kind: "blocked",
        reason: `Target requirement '${matched.identifier || ref}' failed to save${matched.errorMessage ? `: ${matched.errorMessage}` : ""}.`,
      };
    }
    return {
      kind: "blocked",
      reason: `Target requirement '${matched.identifier || ref}' was not saved (${matched.status}).`,
    };
  }

  const boardMatches = (existingBoardRequirements || []).filter(
    (er) => normalizeIdentifier(er?.identifier) === ref && er?.id
  );
  if (boardMatches.length > 1) {
    return {
      kind: "blocked",
      reason: `Ambiguous existing project requirement '${ref}' matches multiple saved requirements.`,
    };
  }
  if (boardMatches.length === 1) {
    return {
      kind: "linked",
      requirementId: boardMatches[0].id,
      label: normalizeIdentifier(boardMatches[0].identifier),
    };
  }

  return {
    kind: "blocked",
    reason: `Referenced requirement '${ref}' does not exist in this backlog or project. Select a valid requirement or mark Standalone.`,
  };
}

export function updateDraftRequirementFields(
  draft: BacklogImportDraft,
  draftKey: string,
  patch: Partial<Pick<DraftRequirementItem, "identifier" | "title" | "description">>,
  rotateKey: (prefix: string) => string = generateClientIdempotencyKey
): BacklogImportDraft {
  return {
    ...draft,
    requirements: draft.requirements.map((r) => {
      if (r.draftKey !== draftKey || r.status === "saved") return r;
      const nextIdentifier = patch.identifier !== undefined ? normalizeIdentifier(patch.identifier) : r.identifier;
      return {
        ...r,
        ...patch,
        identifier: nextIdentifier,
        attemptedTargetIdentifier: undefined,
        status: "pending",
        errorMessage: null,
        // Keep same idempotency key unless user changed payload before retry
        idempotencyKey: rotateKey("req"),
      };
    }),
  };
}

export function updateDraftTaskFields(
  draft: BacklogImportDraft,
  draftKey: string,
  patch: Partial<
    Pick<
      DraftTaskItem,
      "taskKey" | "title" | "description" | "priority" | "targetRequirementRef" | "targetDraftReqKey" | "explicitStandalone"
    >
  >,
  rotateKey: (prefix: string) => string = generateClientIdempotencyKey
): BacklogImportDraft {
  return {
    ...draft,
    tasks: draft.tasks.map((t) => {
      if (t.draftKey !== draftKey || t.status === "saved") return t;
      return {
        ...t,
        ...patch,
        taskKey: patch.taskKey !== undefined ? normalizeIdentifier(patch.taskKey) : t.taskKey,
        targetRequirementRef:
          patch.targetRequirementRef !== undefined
            ? normalizeIdentifier(patch.targetRequirementRef)
            : t.targetRequirementRef,
        attemptedTaskKey: undefined,
        status: "pending",
        errorMessage: null,
        idempotencyKey: rotateKey("task"),
      };
    }),
  };
}

export async function executeBacklogImport(params: {
  projectId: string;
  projectKey?: string;
  expectedWorkspaceId?: string | null;
  draft: BacklogImportDraft;
  existingBoardRequirements: Array<{ id: string; identifier: string; title?: string }>;
  existingBoardTasks: Array<{ id?: string; taskKey: string }>;
  shouldContinue?: () => boolean;
  createRequirement: (
    projectId: string,
    payload: { identifier: string; title: string; description: string },
    idempotencyKey: string
  ) => Promise<{ id: string; identifier?: string }>;
  createTask: (
    projectId: string,
    payload: {
      taskKey: string;
      title: string;
      description: string;
      requirementId?: string;
      priority: TaskPriority;
    },
    idempotencyKey: string
  ) => Promise<{ id: string; taskKey?: string; requirementId?: string | null }>;
  formatError?: (err: unknown, fallback: string) => string;
}): Promise<BacklogImportOutcome> {
  const {
    projectId,
    projectKey,
    expectedWorkspaceId,
    draft,
    existingBoardRequirements,
    existingBoardTasks,
    shouldContinue,
    createRequirement,
    createTask,
    formatError,
  } = params;
  const errFmt = formatError || ((e: unknown, fb: string) => (e instanceof Error && e.message ? e.message : fb));

  const scopeMismatch =
    (Boolean(draft.projectId) && draft.projectId !== projectId) ||
    (Boolean(expectedWorkspaceId) && Boolean(draft.workspaceId) && draft.workspaceId !== expectedWorkspaceId);

  if (scopeMismatch) {
    return {
      workspaceId: draft.workspaceId ?? null,
      projectId: draft.projectId ?? null,
      draft,
      counts: {
        requirementsTotal: draft.requirements.length,
        requirementsSaved: draft.requirements.filter((r) => r.status === "saved").length,
        requirementsFailed: draft.requirements.filter((r) => r.status === "failed").length,
        tasksTotal: draft.tasks.length,
        tasksSaved: draft.tasks.filter((t) => t.status === "saved").length,
        tasksFailed: draft.tasks.filter((t) => t.status === "failed").length,
        tasksSkipped: draft.tasks.filter((t) => t.status === "skipped").length,
      },
      allConfirmedSaved: false,
      anySaved: false,
      cancelled: true,
      summaryMessage: "Sprint Planner draft belongs to another project or workspace. Generate or reopen inside the originating project before importing.",
      bannerTone: "error",
      shouldCloseModal: false,
    };
  }

  const occupiedReqIdentifiers = new Set<string>(
    (existingBoardRequirements || []).map((er) => normalizeIdentifier(er?.identifier)).filter(Boolean)
  );
  // Ensure identifiers reserved by this draft's previously saved items aren't treated as foreign collisions
  for (const dr of draft.requirements) {
    if (dr.status === "saved" && dr.savedIdentifier) {
      occupiedReqIdentifiers.add(normalizeIdentifier(dr.savedIdentifier));
    }
  }

  let nextReqNum = (existingBoardRequirements?.length || 0) + 1;
  const nextRequirements: DraftRequirementItem[] = [];
  let cancelled = false;

  for (const r of draft.requirements) {
    if (shouldContinue && !shouldContinue()) {
      cancelled = true;
      nextRequirements.push(r);
      continue;
    }
    if (r.status === "saved" && r.savedId) {
      nextRequirements.push(r);
      continue;
    }

    const rawId = normalizeIdentifier(r.identifier);
    if (!rawId || !r.title.trim()) {
      nextRequirements.push({
        ...r,
        status: "failed",
        errorMessage: !rawId ? "Requirement identifier is required." : "Requirement title is required.",
      });
      continue;
    }

    // Preserve attemptedTargetIdentifier across timeout/network retries so Idempotency-Key payload matches identically
    let targetId = r.attemptedTargetIdentifier ? normalizeIdentifier(r.attemptedTargetIdentifier) : rawId;
    if (!r.attemptedTargetIdentifier && occupiedReqIdentifiers.has(targetId)) {
      while (occupiedReqIdentifiers.has(`REQ-${String(nextReqNum).padStart(3, "0")}`)) {
        nextReqNum++;
      }
      targetId = `REQ-${String(nextReqNum).padStart(3, "0")}`;
    }

    try {
      const created = await createRequirement(
        projectId,
        {
          identifier: targetId,
          title: r.title.trim(),
          description: r.description.trim() || r.title.trim(),
        },
        r.idempotencyKey
      );
      if (!created?.id) {
        throw new Error(`Requirement '${targetId}' save response did not include an ID.`);
      }
      const persistedId = normalizeIdentifier(created.identifier || targetId) || targetId;
      occupiedReqIdentifiers.add(persistedId);
      nextRequirements.push({
        ...r,
        attemptedTargetIdentifier: targetId,
        status: "saved",
        savedId: created.id,
        savedIdentifier: persistedId,
        errorMessage: null,
      });
    } catch (err) {
      nextRequirements.push({
        ...r,
        attemptedTargetIdentifier: targetId,
        status: "failed",
        errorMessage: errFmt(err, `Failed to save requirement '${targetId}'.`),
      });
    }
  }

  const occupiedTaskKeys = new Set<string>(
    (existingBoardTasks || []).map((t) => normalizeIdentifier(t?.taskKey)).filter(Boolean)
  );
  const projPrefix = normalizeIdentifier(projectKey || draft.projectKey || "TASK") || "TASK";
  let nextTaskNum = 101 + (existingBoardTasks?.length || 0);
  const nextTasks: DraftTaskItem[] = [];

  for (const t of draft.tasks) {
    if (cancelled || (shouldContinue && !shouldContinue())) {
      cancelled = true;
      nextTasks.push(t);
      continue;
    }
    if (t.status === "saved" && t.savedId) {
      nextTasks.push(t);
      continue;
    }

    const rawTaskKey = normalizeIdentifier(t.taskKey);
    if (!rawTaskKey || !t.title.trim()) {
      nextTasks.push({
        ...t,
        status: "skipped",
        errorMessage: !rawTaskKey ? "Task key is required." : "Task title is required.",
      });
      continue;
    }

    const resolution = resolveTargetRequirementForTask(t, nextRequirements, existingBoardRequirements);
    if (resolution.kind === "blocked") {
      nextTasks.push({
        ...t,
        status: "skipped",
        errorMessage: resolution.reason,
      });
      continue;
    }

    let finalTaskKey = t.attemptedTaskKey ? normalizeIdentifier(t.attemptedTaskKey) : rawTaskKey;
    if (!t.attemptedTaskKey && occupiedTaskKeys.has(finalTaskKey)) {
      while (occupiedTaskKeys.has(`${projPrefix}-${nextTaskNum}`)) {
        nextTaskNum++;
      }
      finalTaskKey = `${projPrefix}-${nextTaskNum}`;
    }

    try {
      const created = await createTask(
        projectId,
        {
          taskKey: finalTaskKey,
          title: t.title.trim(),
          description: t.description.trim() || t.title.trim(),
          requirementId: resolution.requirementId,
          priority: t.priority,
        },
        t.idempotencyKey
      );
      if (!created?.id) {
        throw new Error(`Task '${finalTaskKey}' save response did not include an ID.`);
      }
      const savedKey = normalizeIdentifier(created.taskKey || finalTaskKey) || finalTaskKey;
      occupiedTaskKeys.add(savedKey);
      nextTasks.push({
        ...t,
        attemptedTaskKey: finalTaskKey,
        status: "saved",
        savedId: created.id,
        savedTaskKey: savedKey,
        resolvedRequirementId: created.requirementId ?? resolution.requirementId ?? null,
        resolvedRequirementLabel: resolution.label,
        errorMessage: null,
      });
    } catch (err) {
      nextTasks.push({
        ...t,
        attemptedTaskKey: finalTaskKey,
        status: "failed",
        errorMessage: errFmt(err, `Failed to save task '${finalTaskKey}'.`),
      });
    }
  }

  const requirementsSaved = nextRequirements.filter((r) => r.status === "saved").length;
  const requirementsFailed = nextRequirements.filter((r) => r.status === "failed").length;
  const tasksSaved = nextTasks.filter((t) => t.status === "saved").length;
  const tasksFailed = nextTasks.filter((t) => t.status === "failed").length;
  const tasksSkipped = nextTasks.filter((t) => t.status === "skipped").length;

  const counts: BacklogImportCounts = {
    requirementsTotal: nextRequirements.length,
    requirementsSaved,
    requirementsFailed,
    tasksTotal: nextTasks.length,
    tasksSaved,
    tasksFailed,
    tasksSkipped,
  };

  const totalItems = counts.requirementsTotal + counts.tasksTotal;
  const totalSaved = counts.requirementsSaved + counts.tasksSaved;
  const totalUnresolved = counts.requirementsFailed + counts.tasksFailed + counts.tasksSkipped;
  const allConfirmedSaved = !cancelled && totalItems > 0 && totalUnresolved === 0 && totalSaved === totalItems;
  const anySaved = totalSaved > 0;

  let bannerTone: "success" | "warning" | "error";
  let summaryMessage: string;
  if (cancelled) {
    bannerTone = "warning";
    summaryMessage = `Backlog import paused after workspace or project change. Saved items (${counts.requirementsSaved} requirement(s), ${counts.tasksSaved} task(s)) and retry keys are preserved on the original project.`;
  } else if (allConfirmedSaved) {
    bannerTone = "success";
    summaryMessage = `Imported ${counts.requirementsSaved} requirement(s) and ${counts.tasksSaved} task(s).`;
  } else if (anySaved) {
    bannerTone = "warning";
    summaryMessage = `Partial backlog import: ${counts.requirementsSaved}/${counts.requirementsTotal} requirement(s) saved (${counts.requirementsFailed} failed); ${counts.tasksSaved}/${counts.tasksTotal} task(s) saved (${counts.tasksFailed} failed, ${counts.tasksSkipped} skipped).`;
  } else {
    bannerTone = "error";
    summaryMessage = `Backlog import did not save any items (${counts.requirementsFailed} requirement error(s), ${counts.tasksFailed} task error(s), ${counts.tasksSkipped} skipped).`;
  }

  return {
    workspaceId: draft.workspaceId ?? expectedWorkspaceId ?? null,
    projectId: draft.projectId ?? projectId,
    draft: {
      ...draft,
      requirements: nextRequirements,
      tasks: nextTasks,
    },
    counts,
    allConfirmedSaved,
    anySaved,
    cancelled,
    summaryMessage,
    bannerTone,
    shouldCloseModal: allConfirmedSaved,
  };
}
