"use client";

import React, { useState, useEffect, useCallback, useRef, Suspense } from "react";
import Link from "next/link";
import { useParams, useRouter } from "next/navigation";
import {
  Milestone,
  Project,
  ProjectAnalytics,
  ProjectBoardEvent,
  ProjectLabel,
  Requirement,
  Sprint,
  Task,
  TaskPriority,
  TaskSearchParams,
  TaskStatus,
  Team,
  WorkflowColumn,
} from "@/types";
import { useAuth } from "@/lib/auth-context";
import { useTenant } from "@/lib/tenant-context";
import { apiClient, formatUserError } from "@/lib/api-client";
import { workspaceCache } from "@/lib/workspace-cache";
import { MemberPicker } from "@/components/projects/MemberPicker";
import { ProjectFiltersBar } from "@/components/projects/ProjectFiltersBar";
import { SprintManagerPanel } from "@/components/projects/SprintManagerPanel";
import { TaskDetailDrawer } from "@/components/projects/TaskDetailDrawer";
import { WorkflowColumnsModal } from "@/components/projects/WorkflowColumnsModal";
import { DoraMetricsDashboard } from "@/components/projects/DoraMetricsDashboard";
import { ReleaseTimeline } from "@/components/projects/ReleaseTimeline";
import {
  ProjectEditModal,
  RequirementEditModal,
  type EditableRequirement,
} from "@/components/projects/EntityEditModals";
import {
  type AssignableMembersLoadState,
  type BoardSectionLoadState,
  applyTaskPatchOptimistic,
  buildReorderPayload,
  buildTaskSearchQuery,
  computeSprintRolloverState,
  createInitialMembersState,
  createInitialSectionState,
  executeWorkspaceScopedMembersLoad,
  executeWorkspaceScopedSectionLoad,
  filterAndSortBoardTasks,
  filterProjectRequirements,
  resolveBoardRequirementSelectionAfterRefresh,
  resolveTaskAssigneeLabel,
} from "@/lib/project-board-helpers";
import { generateClientIdempotencyKey } from "@/lib/sprint-planner-helpers";
import {
  FolderGit2,
  Layers,
  Pencil,
  Plus,
  GitPullRequest,
  CheckCircle2,
  ArrowRight,
  Tag,
  User,
  Users,
  Sparkles,
  Loader2,
  AlertCircle,
  Radio,
  ArrowLeft,
  FileText,
  X,
} from "lucide-react";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import {
  Dialog,
  DialogHeader,
  DialogTitle,
  DialogDescription,
  DialogClose,
  DialogFooter,
} from "@/components/ui/dialog";
import { ConfirmDialog } from "@/components/ui/confirm-dialog";
import { PageSkeleton } from "@/components/ui/skeleton";
import { Input } from "@/components/ui/input";

const COLUMNS: { id: TaskStatus; label: string; dotColor: string; borderColor: string }[] = [
  { id: "TODO", label: "To Do", dotColor: "bg-zinc-500", borderColor: "border-[#1C1C21]" },
  { id: "IN_PROGRESS", label: "In Progress", dotColor: "bg-sky-400", borderColor: "border-sky-500/25" },
  { id: "IN_REVIEW", label: "In Review", dotColor: "bg-amber-400", borderColor: "border-amber-500/25" },
  { id: "DONE", label: "Verified & Done", dotColor: "bg-emerald-400", borderColor: "border-emerald-500/25" },
];

function ProjectDetailContent() {
  const params = useParams();
  const router = useRouter();
  const rawProjectId = params?.projectId as string | undefined;
  const { user } = useAuth();
  const { activeWorkspace, currentOrg, isPersonalWorkspace, isLoading: isTenantLoading } = useTenant();

  const [project, setProject] = useState<Project | null>(null);
  const [teams, setTeams] = useState<Team[]>([]);
  const [tasksState, setTasksState] = useState<BoardSectionLoadState<Task>>(() =>
    createInitialSectionState<Task>(activeWorkspace?.id ?? null, rawProjectId ?? null)
  );
  const [requirementsState, setRequirementsState] = useState<BoardSectionLoadState<any>>(() =>
    createInitialSectionState<any>(activeWorkspace?.id ?? null, rawProjectId ?? null)
  );
  const [repositories, setRepositories] = useState<any[]>([]);
  const [sprints, setSprints] = useState<Sprint[]>([]);
  const [milestones, setMilestones] = useState<Milestone[]>([]);
  const [labels, setLabels] = useState<ProjectLabel[]>([]);
  const [workflowColumns, setWorkflowColumns] = useState<WorkflowColumn[]>([]);
  const [analytics, setAnalytics] = useState<ProjectAnalytics | null>(null);
  const [boardScope, setBoardScope] = useState<string>("ALL");
  const [filters, setFilters] = useState<TaskSearchParams>({});
  const [selectedTaskIds, setSelectedTaskIds] = useState<string[]>([]);
  const [drawerTask, setDrawerTask] = useState<Task | null>(null);
  const [editingRequirement, setEditingRequirement] = useState<EditableRequirement | null>(null);
  const [showEditProjectModal, setShowEditProjectModal] = useState(false);
  const [showWorkflowModal, setShowWorkflowModal] = useState(false);
  const [draggingTaskId, setDraggingTaskId] = useState<string | null>(null);
  const [liveConnected, setLiveConnected] = useState(false);
  const [doraRefreshTick, setDoraRefreshTick] = useState(0);
  const [isExporting, setIsExporting] = useState(false);
  const [isBulkUpdating, setIsBulkUpdating] = useState(false);
  const [isLoading, setIsLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [notification, setNotification] = useState<string | null>(null);

  const tasks = tasksState.items;
  const requirements = requirementsState.items;
  const setTasks = useCallback((updater: Task[] | ((prev: Task[]) => Task[])) => {
    setTasksState((prev) => {
      const nextItems = typeof updater === "function" ? updater(prev.items) : updater;
      return {
        ...prev,
        status: nextItems.length === 0 ? "empty" : "ready",
        items: nextItems,
        errorMessage: null,
      };
    });
  }, []);
  const setRequirements = useCallback((updater: any[] | ((prev: any[]) => any[])) => {
    setRequirementsState((prev) => {
      const nextItems = typeof updater === "function" ? updater(prev.items) : updater;
      return {
        ...prev,
        status: nextItems.length === 0 ? "empty" : "ready",
        items: nextItems,
        errorMessage: null,
      };
    });
  }, []);

  const notificationTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  const expansionSeqRef = useRef<number>(0);
  const [todayEpochMs, setTodayEpochMs] = useState<number | null>(null);
  const [pendingUnlinkRepo, setPendingUnlinkRepo] = useState<{ id: string; name: string } | null>(null);
  const [isUnlinkingRepo, setIsUnlinkingRepo] = useState(false);

  useEffect(() => {
    setTodayEpochMs(Date.now());
    return () => {
      if (notificationTimerRef.current) clearTimeout(notificationTimerRef.current);
    };
  }, []);

  const showNotification = (msg: string) => {
    setNotification(msg);
    if (notificationTimerRef.current) clearTimeout(notificationTimerRef.current);
    notificationTimerRef.current = setTimeout(() => setNotification(null), 4000);
  };

  // Create Task modal state
  const [showTaskModal, setShowTaskModal] = useState(false);
  const [taskTitle, setTaskTitle] = useState("");
  const [taskKey, setTaskKey] = useState("");
  const [selectedReqId, setSelectedReqId] = useState("");
  const [priority, setPriority] = useState<TaskPriority>("HIGH");
  const [assignee, setAssignee] = useState("");
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [assigningTaskId, setAssigningTaskId] = useState<string | null>(null);
  const [showRequirementsPanel, setShowRequirementsPanel] = useState(false);
  const [membersState, setMembersState] = useState<AssignableMembersLoadState>(() =>
    createInitialMembersState(activeWorkspace?.id ?? null, rawProjectId ?? null)
  );
  const activeWorkspaceIdRef = useRef<string | null>(activeWorkspace?.id ?? null);
  const activeProjectIdRef = useRef<string | null>(rawProjectId ?? null);
  const boardRequestSeqRef = useRef<number>(0);
  const tasksRequestSeqRef = useRef<number>(0);
  const requirementsRequestSeqRef = useRef<number>(0);
  const membersRequestSeqRef = useRef<number>(0);
  const hasExplicitReqSelectionRef = useRef<boolean>(false);
  const isSubmittingTaskRef = useRef<boolean>(false);
  const isSubmittingReqRef = useRef<boolean>(false);
  const isSubmittingRepoRef = useRef<boolean>(false);
  const taskIdemKeyRef = useRef<string | null>(null);
  const reqIdemKeyRef = useRef<string | null>(null);
  const linkRepoIdemKeyRef = useRef<string | null>(null);

  // Create Requirement modal state
  const [showReqModal, setShowReqModal] = useState(false);
  const [reqIdentifier, setReqIdentifier] = useState("");
  const [reqTitle, setReqTitle] = useState("");
  const [reqDescription, setReqDescription] = useState("");
  const [isSubmittingReq, setIsSubmittingReq] = useState(false);

  // Link Repository modal state
  const [showRepoModal, setShowRepoModal] = useState(false);
  const [availableRepos, setAvailableRepos] = useState<any[]>([]);
  const [selectedRepoToLink, setSelectedRepoToLink] = useState("");
  const [isLoadingAvailableRepos, setIsLoadingAvailableRepos] = useState(false);
  const [isSubmittingRepo, setIsSubmittingRepo] = useState(false);

  const loadAssignableMembers = useCallback(
    async (projectIdToLoad: string) => {
      const wsId = activeWorkspace?.id || "default";
      const seq = ++membersRequestSeqRef.current;
      setMembersState((prev) => ({
        ...prev,
        status: "loading",
        workspaceId: wsId,
        projectId: projectIdToLoad,
        members:
          prev.projectId === projectIdToLoad && prev.workspaceId === wsId
            ? prev.members
            : [],
        errorMessage: null,
        requestSeq: seq,
      }));

      const outcome = await executeWorkspaceScopedMembersLoad({
        workspaceId: wsId,
        projectId: projectIdToLoad,
        requestSeq: seq,
        fetcher: (id) => apiClient.get(`/api/v1/projects/${id}/assignable-members`),
        isCurrentRequest: (reqWsId, reqProjId, reqSeq) =>
          membersRequestSeqRef.current === reqSeq &&
          (activeWorkspaceIdRef.current || "default") === reqWsId &&
          activeProjectIdRef.current === reqProjId,
        onErrorFormat: (err) => formatUserError(err, "Could not load teammates."),
      });

      if (!outcome.ignored) {
        setMembersState(outcome.state);
        setAssignee((prevAssignee) =>
          outcome.state.canAssign &&
            prevAssignee &&
            outcome.state.members.some((m) => m.userId === prevAssignee)
            ? prevAssignee
            : ""
        );
      }
    },
    [activeWorkspace?.id]
  );

  useEffect(() => {
    const nextWsId = activeWorkspace?.id ?? null;
    if (activeWorkspaceIdRef.current !== nextWsId) {
      activeWorkspaceIdRef.current = nextWsId;
      boardRequestSeqRef.current += 1;
      tasksRequestSeqRef.current += 1;
      requirementsRequestSeqRef.current += 1;
      membersRequestSeqRef.current += 1;
      hasExplicitReqSelectionRef.current = false;
      taskIdemKeyRef.current = null;
      reqIdemKeyRef.current = null;
      linkRepoIdemKeyRef.current = null;
      setSelectedReqId("");
      setAssignee("");
      setMembersState(createInitialMembersState(nextWsId, rawProjectId ?? null));
      setTasksState(createInitialSectionState<Task>(nextWsId, rawProjectId ?? null));
      setRequirementsState(createInitialSectionState<any>(nextWsId, rawProjectId ?? null));
      setAvailableRepos([]);
      setSelectedRepoToLink("");
      setTeams([]);
    }
  }, [activeWorkspace?.id, rawProjectId]);

  useEffect(() => {
    activeProjectIdRef.current = rawProjectId ?? null;
  }, [rawProjectId]);

  const loadProjectTasks = useCallback(
    async (projectIdToLoad: string) => {
      const wsId = activeWorkspace?.id || "default";
      const seq = ++tasksRequestSeqRef.current;
      setTasksState((prev) => ({
        ...prev,
        status: "loading",
        workspaceId: wsId,
        projectId: projectIdToLoad,
        items: prev.projectId === projectIdToLoad && prev.workspaceId === wsId ? prev.items : [],
        errorMessage: null,
        requestSeq: seq,
      }));
      const outcome = await executeWorkspaceScopedSectionLoad<Task>({
        workspaceId: wsId,
        projectId: projectIdToLoad,
        requestSeq: seq,
        fetcher: (id) => apiClient.get<any[]>(`/api/v1/projects/${id}/tasks`),
        isCurrentRequest: (reqWsId, reqProjId, reqSeq) =>
          tasksRequestSeqRef.current === reqSeq &&
          (activeWorkspaceIdRef.current || "default") === reqWsId &&
          activeProjectIdRef.current === reqProjId,
        mapItems: (raw) =>
          raw.map((t) => ({
            id: t.id,
            projectId: t.projectId || projectIdToLoad,
            requirementId: t.requirementId,
            sprintId: t.sprintId ?? null,
            milestoneId: t.milestoneId ?? null,
            parentTaskId: t.parentTaskId ?? null,
            subtaskTotal: t.subtaskTotal ?? 0,
            subtaskDone: t.subtaskDone ?? 0,
            taskKey: t.taskKey,
            requirementKey: t.requirementKey,
            title: t.title,
            description: t.description || "",
            status: t.status || "TODO",
            priority: t.priority || "MEDIUM",
            taskType: t.taskType || "TASK",
            startDate: t.startDate ?? null,
            dueDate: t.dueDate ?? null,
            storyPoints: t.storyPoints ?? null,
            estimatedHours: t.estimatedHours ?? null,
            loggedHours: t.loggedHours ?? 0,
            boardRank: t.boardRank || "m",
            labels: Array.isArray(t.labels) ? t.labels : [],
            assigneeId: t.assigneeId ?? null,
            assigneeName: resolveTaskAssigneeLabel(t),
            branchName: t.branchName,
            linkedPrNumber: t.linkedPrNumber,
            wipWarning: t.wipWarning ?? null,
            version: t.version,
            createdAt: t.createdAt,
            updatedAt: t.updatedAt || t.createdAt || "",
          })),
        onErrorFormat: (err) => formatUserError(err, "Could not load project tasks."),
        fallbackError: "Could not load project tasks.",
      });
      if (!outcome.ignored) {
        setTasksState(outcome.state);
      }
    },
    [activeWorkspace?.id]
  );

  const loadProjectRequirements = useCallback(
    async (projectIdToLoad: string) => {
      const wsId = activeWorkspace?.id || "default";
      const seq = ++requirementsRequestSeqRef.current;
      setRequirementsState((prev) => ({
        ...prev,
        status: "loading",
        workspaceId: wsId,
        projectId: projectIdToLoad,
        items: prev.projectId === projectIdToLoad && prev.workspaceId === wsId ? prev.items : [],
        errorMessage: null,
        requestSeq: seq,
      }));
      const outcome = await executeWorkspaceScopedSectionLoad<any>({
        workspaceId: wsId,
        projectId: projectIdToLoad,
        requestSeq: seq,
        fetcher: (id) => apiClient.get<any[]>(`/api/v1/projects/${id}/requirements`),
        isCurrentRequest: (reqWsId, reqProjId, reqSeq) =>
          requirementsRequestSeqRef.current === reqSeq &&
          (activeWorkspaceIdRef.current || "default") === reqWsId &&
          activeProjectIdRef.current === reqProjId,
        onErrorFormat: (err) => formatUserError(err, "Could not load project requirements."),
        fallbackError: "Could not load project requirements.",
      });
      if (!outcome.ignored) {
        setRequirementsState(outcome.state);
        if (outcome.state.status === "ready" || outcome.state.status === "empty") {
          setSelectedReqId((prevReqId) =>
            resolveBoardRequirementSelectionAfterRefresh(
              prevReqId,
              outcome.state.items,
              hasExplicitReqSelectionRef.current
            )
          );
        }
      }
    },
    [activeWorkspace?.id]
  );

  const fetchProjectData = useCallback(async () => {
    if (isTenantLoading) return;
    if (!rawProjectId) {
      setError("No project ID specified in URL route.");
      setIsLoading(false);
      return;
    }

    const wsId = activeWorkspace?.id || "default";
    const orgId = !isPersonalWorkspace ? (currentOrg?.id ?? activeWorkspace?.organizationId ?? null) : null;
    const seq = ++boardRequestSeqRef.current;
    setIsLoading(true);
    setError(null);

    try {
      // Fan out project details, repo links, teams, tasks, requirements, and members concurrently
      const tasksPromise = loadProjectTasks(rawProjectId);
      const reqsPromise = loadProjectRequirements(rawProjectId);
      const membersPromise = loadAssignableMembers(rawProjectId);

      const [projRes, reposRes, teamsRes] = await Promise.allSettled([
        apiClient.get<any>(`/api/v1/projects/${rawProjectId}`),
        apiClient.get<any[]>(`/api/v1/projects/${rawProjectId}/repositories`),
        orgId ? apiClient.listOrganizationTeams(orgId) : Promise.resolve([] as Team[]),
      ]);

      if (
        boardRequestSeqRef.current !== seq ||
        (activeWorkspaceIdRef.current || "default") !== wsId ||
        activeProjectIdRef.current !== rawProjectId
      ) {
        return;
      }

      if (projRes.status === "fulfilled" && projRes.value) {
        const p = projRes.value;
        setProject({
          id: p.id,
          organizationId: p.organizationId,
          workspaceId: p.workspaceId,
          teamId: p.teamId ?? null,
          key: p.key,
          name: p.name,
          description: p.description || "",
          repositoryName: p.repositoryName ?? null,
          repositoryUrl: p.repositoryUrl ?? null,
          requirementCount: p.requirementCount ?? 0,
          taskCount: p.taskCount ?? 0,
          healthScore: p.healthScore ?? null,
          updatedAt: p.updatedAt || p.createdAt || "",
        });
      } else {
        throw new Error("Could not find project with ID: " + rawProjectId);
      }

      if (reposRes.status === "fulfilled" && Array.isArray(reposRes.value)) {
        setRepositories(reposRes.value);
      } else {
        setRepositories([]);
      }

      if (teamsRes.status === "fulfilled" && Array.isArray(teamsRes.value)) {
        setTeams(teamsRes.value);
      }

      setIsLoading(false);
      await Promise.allSettled([tasksPromise, reqsPromise, membersPromise]);
    } catch (err: any) {
      if (
        boardRequestSeqRef.current === seq &&
        (activeWorkspaceIdRef.current || "default") === wsId &&
        activeProjectIdRef.current === rawProjectId
      ) {
        console.warn("Failed to load project details:", err);
        setError(formatUserError(err, "Failed to load project details from Gateway."));
      }
    } finally {
      if (
        boardRequestSeqRef.current === seq &&
        (activeWorkspaceIdRef.current || "default") === wsId &&
        activeProjectIdRef.current === rawProjectId
      ) {
        setIsLoading(false);
      }
    }
  }, [rawProjectId, activeWorkspace?.id, activeWorkspace?.organizationId, currentOrg?.id, isPersonalWorkspace, isTenantLoading, loadProjectTasks, loadProjectRequirements, loadAssignableMembers]);

  const loadExpansionMetadata = useCallback(async (projectIdToLoad: string) => {
    const reqWsId = activeWorkspaceIdRef.current || "default";
    const seq = ++expansionSeqRef.current;
    const [spRes, msRes, lblRes, wfRes, anRes] = await Promise.allSettled([
      apiClient.listSprints<Sprint[]>(projectIdToLoad),
      apiClient.listMilestones<Milestone[]>(projectIdToLoad),
      apiClient.listProjectLabels<ProjectLabel[]>(projectIdToLoad),
      apiClient.getProjectWorkflow<WorkflowColumn[]>(projectIdToLoad),
      apiClient.getProjectAnalytics<ProjectAnalytics>(projectIdToLoad),
    ]);
    if (
      seq !== expansionSeqRef.current ||
      activeProjectIdRef.current !== projectIdToLoad ||
      (activeWorkspaceIdRef.current || "default") !== reqWsId
    ) {
      return;
    }
    if (spRes.status === "fulfilled" && Array.isArray(spRes.value)) setSprints(spRes.value);
    if (msRes.status === "fulfilled" && Array.isArray(msRes.value)) setMilestones(msRes.value);
    if (lblRes.status === "fulfilled" && Array.isArray(lblRes.value)) setLabels(lblRes.value);
    if (wfRes.status === "fulfilled" && Array.isArray(wfRes.value)) setWorkflowColumns(wfRes.value);
    if (anRes.status === "fulfilled" && anRes.value) setAnalytics(anRes.value);
  }, []);

  useEffect(() => {
    fetchProjectData();
    if (rawProjectId && !isTenantLoading) {
      void loadExpansionMetadata(rawProjectId);
    }
  }, [fetchProjectData, rawProjectId, isTenantLoading, loadExpansionMetadata]);

  useEffect(() => {
    if (!rawProjectId || isTenantLoading) return;
    const controller = new AbortController();
    let refreshTimer: ReturnType<typeof setTimeout> | null = null;
    let retryTimer: ReturnType<typeof setTimeout> | null = null;
    const streamPath = `/api/v1/projects/${rawProjectId}/events/stream`;

    const waitForReconnect = (ms: number) =>
      new Promise<void>((resolve) => {
        if (controller.signal.aborted) {
          resolve();
          return;
        }
        const onAbort = () => {
          if (retryTimer) {
            clearTimeout(retryTimer);
            retryTimer = null;
          }
          controller.signal.removeEventListener("abort", onAbort);
          resolve();
        };
        retryTimer = setTimeout(() => {
          retryTimer = null;
          controller.signal.removeEventListener("abort", onAbort);
          resolve();
        }, ms);
        controller.signal.addEventListener("abort", onAbort, { once: true });
      });

    const connectLoop = async () => {
      let backoffMs = 1000;
      while (!controller.signal.aborted) {
        try {
          const res = await fetch(`${apiClient.getBaseUrl()}${streamPath}`, {
            method: "GET",
            headers: apiClient.getStreamHeaders(streamPath),
            signal: controller.signal,
          });
          if (!res.ok) {
            setLiveConnected(false);
            if (res.status === 401 || res.status === 403 || res.status === 404) {
              return;
            }
          } else if (res.body) {
            setLiveConnected(true);
            backoffMs = 1000;
            const reader = res.body.getReader();
            const decoder = new TextDecoder();
            let buffer = "";
            while (!controller.signal.aborted) {
              const { value, done } = await reader.read();
              if (done) break;
              buffer += decoder.decode(value, { stream: true });
              const frames = buffer.split(/\r?\n\r?\n/);
              buffer = frames.pop() || "";
              for (const frame of frames) {
                const dataLine = frame
                  .split(/\r?\n/)
                  .find((line) => line.startsWith("data:"));
                if (!dataLine) continue;
                try {
                  const evt = JSON.parse(dataLine.slice(5).trim()) as ProjectBoardEvent;
                  if (evt.eventType && evt.eventType !== "CONNECTED" && evt.eventType !== "HEARTBEAT") {
                    if (refreshTimer) clearTimeout(refreshTimer);
                    refreshTimer = setTimeout(() => {
                      void loadProjectTasks(rawProjectId);
                      void loadExpansionMetadata(rawProjectId);
                    }, 300);
                  }
                } catch {
                  // ignore heartbeat / partial JSON
                }
              }
            }
          }
        } catch {
          // aborted or transient disconnect
        } finally {
          setLiveConnected(false);
        }

        if (controller.signal.aborted) break;
        const delay = backoffMs;
        backoffMs = Math.min(30000, backoffMs * 2);
        await waitForReconnect(delay);
      }
    };

    void connectLoop();
    return () => {
      controller.abort();
      if (refreshTimer) clearTimeout(refreshTimer);
      if (retryTimer) clearTimeout(retryTimer);
    };
  }, [rawProjectId, activeWorkspace?.id, isTenantLoading, loadProjectTasks, loadExpansionMetadata]);

  const handleCreateTask = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!taskTitle.trim() || !rawProjectId || isSubmittingTaskRef.current) return;

    isSubmittingTaskRef.current = true;
    setIsSubmitting(true);
    setError(null);
    if (!taskIdemKeyRef.current) {
      taskIdemKeyRef.current = generateClientIdempotencyKey("task");
    }

    try {
      const generatedKey = taskKey.trim() || `${project?.key || "TASK"}-${Date.now().toString().slice(-4)}`;
      const payload: any = {
        taskKey: generatedKey,
        title: taskTitle.trim(),
        description: "Task added to project board.",
        priority,
      };

      if (selectedReqId) {
        payload.requirementId = selectedReqId;
      }

      if (membersState.canAssign && assignee) {
        payload.assigneeId = assignee;
      }

      const created = await apiClient.post<any>(
        `/api/v1/projects/${rawProjectId}/tasks`,
        payload,
        { headers: { "Idempotency-Key": taskIdemKeyRef.current } }
      );
      taskIdemKeyRef.current = null;

      const newTask: Task = {
        id: created.id,
        projectId: rawProjectId,
        requirementId: created.requirementId,
        taskKey: created.taskKey || generatedKey,
        requirementKey: created.requirementKey,
        title: created.title || taskTitle.trim(),
        description: created.description || "",
        status: created.status || "TODO",
        priority: created.priority || priority,
        assigneeId: created.assigneeId ?? null,
        assigneeName: resolveTaskAssigneeLabel(created, membersState.members),
        version: created.version,
        updatedAt: created.updatedAt || new Date().toISOString(),
      };

      setTasks((prev) => [...prev, newTask]);
      setShowTaskModal(false);
      setTaskTitle("");
      setTaskKey("");
      setSelectedReqId("");
      setAssignee("");
      hasExplicitReqSelectionRef.current = false;
      workspaceCache.invalidateScope({ workspaceId: activeWorkspace?.id, projectId: rawProjectId });
      await fetchProjectData();
    } catch (err: any) {
      console.error("Failed to create task on backend:", err);
      setError(formatUserError(err, "Failed to create task on server."));
    } finally {
      isSubmittingTaskRef.current = false;
      setIsSubmitting(false);
    }
  };

  const handleCreateRequirement = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!reqTitle.trim() || !rawProjectId || isSubmittingReqRef.current) return;

    isSubmittingReqRef.current = true;
    setIsSubmittingReq(true);
    setError(null);
    if (!reqIdemKeyRef.current) {
      reqIdemKeyRef.current = generateClientIdempotencyKey("req");
    }

    try {
      const generatedId = reqIdentifier.trim() || `REQ-${project?.key || "SYS"}-${Date.now().toString().slice(-4)}`;
      const payload = {
        identifier: generatedId,
        title: reqTitle.trim(),
        description: reqDescription.trim() || "Engineering requirement specification.",
      };

      const created: any = await apiClient.post<any>(
        `/api/v1/projects/${rawProjectId}/requirements`,
        payload,
        { headers: { "Idempotency-Key": reqIdemKeyRef.current } }
      );
      reqIdemKeyRef.current = null;
      setRequirements((prev) => [...prev, created]);
      setShowReqModal(false);
      setReqIdentifier("");
      setReqTitle("");
      setReqDescription("");
      setProject((prev) => prev ? { ...prev, requirementCount: (prev.requirementCount || 0) + 1 } : prev);
      showNotification(`✓ Engineering requirement ${created?.identifier || generatedId} created successfully!`);
      workspaceCache.invalidateScope({ workspaceId: activeWorkspace?.id, projectId: rawProjectId });
      await fetchProjectData();
    } catch (err: any) {
      console.error("Failed to create requirement on backend:", err);
      setError(formatUserError(err, "Failed to create requirement."));
    } finally {
      isSubmittingReqRef.current = false;
      setIsSubmittingReq(false);
    }
  };

  const handleOpenRepoModal = async () => {
    linkRepoIdemKeyRef.current = null;
    setShowRepoModal(true);
    setIsLoadingAvailableRepos(true);
    try {
      const wsId = project?.workspaceId || activeWorkspace?.id;
      const url = wsId ? `/api/v1/repositories?workspaceId=${wsId}` : "/api/v1/repositories";
      const repos = await apiClient.get<any[]>(url);
      setAvailableRepos(Array.isArray(repos) ? repos : []);
    } catch (err) {
      console.warn("Could not fetch available repositories:", err);
      setAvailableRepos([]);
    } finally {
      setIsLoadingAvailableRepos(false);
    }
  };

  const handleUnlinkRepo = async (repoId: string, repoName: string) => {
    if (!rawProjectId) return;
    setIsUnlinkingRepo(true);
    try {
      await apiClient.unlinkProjectRepository(rawProjectId, repoId);
      setPendingUnlinkRepo(null);
      showNotification(`✓ Repository "${repoName}" unlinked from project.`);
      workspaceCache.invalidateScope({ workspaceId: activeWorkspace?.id, projectId: rawProjectId });
      await fetchProjectData();
    } catch (err: any) {
      console.error("Failed to unlink repository:", err);
      setError(formatUserError(err, "Failed to unlink repository."));
    } finally {
      setIsUnlinkingRepo(false);
    }
  };

  const handleLinkRepo = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!selectedRepoToLink || !rawProjectId || isSubmittingRepoRef.current) return;

    isSubmittingRepoRef.current = true;
    setIsSubmittingRepo(true);
    setError(null);
    if (!linkRepoIdemKeyRef.current) {
      linkRepoIdemKeyRef.current = generateClientIdempotencyKey("repolink");
    }

    try {
      const selected = availableRepos.find((r) => r.id === selectedRepoToLink);
      const repoName = selected?.fullName || selectedRepoToLink;

      const alreadyLinked = repositories.some(
        (r) => r.repositoryId === selectedRepoToLink || r.id === selectedRepoToLink || r.repositoryName === repoName
      );
      if (alreadyLinked) {
        setProject((prev) => prev ? { ...prev, repositoryName: repoName } : prev);
        setShowRepoModal(false);
        setSelectedRepoToLink("");
        showNotification(`✓ Repository "${repoName}" is already linked to this project!`);
        return;
      }

      const link: any = await apiClient.linkProjectRepository<any>(
        rawProjectId,
        selectedRepoToLink,
        repoName,
        { headers: { "Idempotency-Key": linkRepoIdemKeyRef.current } }
      );
      linkRepoIdemKeyRef.current = null;
      setRepositories((prev) =>
        prev.some((r) => (r.repositoryId || r.id) === (link.repositoryId || link.id))
          ? prev
          : [...prev, link]
      );
      setProject((prev) => prev ? { ...prev, repositoryName: link?.repositoryName || repoName } : prev);
      setShowRepoModal(false);
      setSelectedRepoToLink("");
      showNotification(`✓ Repository "${link?.repositoryName || repoName}" linked to project successfully!`);
      workspaceCache.invalidateScope({ workspaceId: activeWorkspace?.id, projectId: rawProjectId });
      await fetchProjectData();
    } catch (err: any) {
      console.error("Failed to link repository:", err);
      const msg = err?.message || "";
      if (msg.includes("already linked") || err?.status === 409) {
        const selected = availableRepos.find((r) => r.id === selectedRepoToLink);
        const repoName = selected?.fullName || selectedRepoToLink;
        setProject((prev) => prev ? { ...prev, repositoryName: repoName } : prev);
        setShowRepoModal(false);
        setSelectedRepoToLink("");
        linkRepoIdemKeyRef.current = null;
        showNotification(`✓ Repository "${repoName}" is already linked to this project!`);
        await fetchProjectData();
      } else {
        setError(formatUserError(err, "Failed to link repository."));
      }
    } finally {
      isSubmittingRepoRef.current = false;
      setIsSubmittingRepo(false);
    }
  };

  const handleAssignTask = async (taskId: string, nextAssigneeId: string, version?: number) => {
    setAssigningTaskId(taskId);
    setError(null);
    try {
      const updated = await apiClient.patch<Task>(`/api/v1/tasks/${taskId}/assignee`, {
        assigneeId: nextAssigneeId || null,
        version: version ?? undefined,
      });
      const resolvedLabel = resolveTaskAssigneeLabel(updated, membersState.members);
      setTasks((prev) =>
        prev.map((t) =>
          t.id === taskId
            ? {
              ...t,
              assigneeId: updated.assigneeId ?? null,
              assigneeName: resolvedLabel,
              version: updated.version ?? t.version,
            }
            : t
        )
      );
      showNotification(
        updated.assigneeId
          ? `✓ Assigned task to ${resolvedLabel}`
          : "✓ Task marked as Unassigned"
      );
    } catch (err: any) {
      console.error("Failed to assign task:", err);
      setError(formatUserError(err, "Could not assign task. Existing assignment preserved."));
    } finally {
      setAssigningTaskId(null);
    }
  };

  const moveTask = async (taskId: string, newStatus: TaskStatus) => {
    // Optimistic UI update
    setTasks((prev) =>
      prev.map((t) => (t.id === taskId ? { ...t, status: newStatus } : t))
    );

    try {
      const updated = await apiClient.patch<Task>(`/api/v1/tasks/${taskId}/status`, { status: newStatus });
      if (updated?.wipWarning) {
        showNotification(`⚠ ${updated.wipWarning}`);
      }
      if (updated?.id) {
        setTasks((prev) => applyTaskPatchOptimistic(prev, taskId, updated));
      }
    } catch (err: any) {
      console.error("Failed to update task status on backend:", err);
      setError(formatUserError(err, "Failed to update task status."));
      // Revert / re-fetch on failure
      fetchProjectData();
    }
  };

  const handleCardDropOnColumn = async (targetStatus: TaskStatus, insertIndex: number) => {
    if (!draggingTaskId || !rawProjectId) return;
    const movedId = draggingTaskId;
    setDraggingTaskId(null);

    const destColumnTasks = filteredBoardTasks.filter((t) => t.status === targetStatus);
    const payload = buildReorderPayload(destColumnTasks, movedId, targetStatus, insertIndex);
    setTasks((prev) => applyTaskPatchOptimistic(prev, movedId, { status: targetStatus }));

    try {
      const updated = await apiClient.reorderTask<Task>(movedId, payload);
      setTasks((prev) => applyTaskPatchOptimistic(prev, movedId, updated));
      if (updated?.wipWarning) {
        showNotification(`⚠ ${updated.wipWarning}`);
      }
      void loadExpansionMetadata(rawProjectId);
    } catch (err: any) {
      setError(formatUserError(err, "Failed to reorder card."));
      void loadProjectTasks(rawProjectId);
    }
  };

  const handleBulkUpdate = async (payload: {
    status?: TaskStatus;
    priority?: TaskPriority;
    assigneeId?: string | null;
    clearAssignee?: boolean;
    sprintId?: string | null;
    clearSprint?: boolean;
  }) => {
    if (!rawProjectId || selectedTaskIds.length === 0) return;
    setIsBulkUpdating(true);
    try {
      await apiClient.bulkUpdateTasks<Task[]>(rawProjectId, {
        taskIds: selectedTaskIds,
        ...payload,
      });
      setSelectedTaskIds([]);
      await loadProjectTasks(rawProjectId);
      await loadExpansionMetadata(rawProjectId);
      showNotification(`✓ Updated ${selectedTaskIds.length} items`);
    } catch (err: unknown) {
      setError(formatUserError(err, "Bulk update failed."));
    } finally {
      setIsBulkUpdating(false);
    }
  };

  const handleExportTasks = async (format: "csv" | "json") => {
    if (!rawProjectId) return;
    setIsExporting(true);
    try {
      const scopedParams: TaskSearchParams = {
        ...filters,
        ...(boardScope === "BACKLOG" ? { backlogOnly: true } : boardScope !== "ALL" ? { sprintId: boardScope } : {}),
      };
      const blob = await apiClient.exportProjectTasks(
        rawProjectId,
        format,
        buildTaskSearchQuery(scopedParams)
      );
      const url = URL.createObjectURL(blob);
      const a = document.createElement("a");
      a.href = url;
      a.download = `${project?.key || "project"}-tasks.${format}`;
      a.click();
      URL.revokeObjectURL(url);
    } catch (err: unknown) {
      setError(formatUserError(err, "Failed to export project tasks."));
    } finally {
      setIsExporting(false);
    }
  };

  const effectiveSearchParams: TaskSearchParams = {
    ...filters,
    ...(boardScope === "BACKLOG" ? { backlogOnly: true } : boardScope !== "ALL" ? { sprintId: boardScope } : {}),
  };
  const filteredBoardTasks = filterAndSortBoardTasks(tasks, effectiveSearchParams);

  const visibleColumns = React.useMemo(() => {
    const colMap = new Map(workflowColumns.map((c) => [c.statusKey, c]));
    const base = COLUMNS.map((c) => {
      const custom = colMap.get(c.id);
      return {
        ...c,
        label: custom?.displayName || c.label,
        wipLimit: custom?.wipLimit ?? null,
      };
    });
    const hasBlocked = filteredBoardTasks.some((t) => t.status === "BLOCKED") || colMap.get("BLOCKED")?.wipLimit != null;
    if (hasBlocked) {
      const blk = colMap.get("BLOCKED");
      base.splice(3, 0, {
        id: "BLOCKED" as TaskStatus,
        label: blk?.displayName || "Blocked",
        dotColor: "bg-rose-400",
        borderColor: "border-rose-500/25",
        wipLimit: blk?.wipLimit ?? null,
      });
    }
    return base;
  }, [workflowColumns, filteredBoardTasks]);

  if (isLoading) {
    return (
      <div className="flex flex-col items-center justify-center min-h-[400px] space-y-3">
        <Loader2 className="h-6 w-6 animate-spin text-zinc-400" />
        <p className="text-xs font-mono text-zinc-400">Loading project details and task board...</p>
      </div>
    );
  }

  if (error && !project) {
    return (
      <div className="space-y-4">
        <div className="flex items-center gap-3">
          <Button variant="outline" size="sm" onClick={() => router.push("/projects")} className="gap-1.5 h-8">
            <ArrowLeft className="h-3.5 w-3.5" />
            Back to Projects
          </Button>
        </div>
        <div className="p-6 rounded-lg border border-rose-500/30 bg-rose-950/20 text-center space-y-2.5">
          <AlertCircle className="mx-auto h-6 w-6 text-rose-400" />
          <h2 className="text-sm font-semibold text-zinc-100">Project Not Found</h2>
          <p className="text-xs text-zinc-300 max-w-md mx-auto">{error}</p>
        </div>
      </div>
    );
  }

  const canUserCreateTasks =
    (membersState.status !== "ready" && membersState.status !== "empty") ||
    membersState.canCreateTasks;
  const isTasksError = tasksState.status === "error";
  const isRequirementsError = requirementsState.status === "error";
  const linkedRepo = repositories[0]?.repositoryName || project?.repositoryName;
  const projectRequirements = filterProjectRequirements(requirements, rawProjectId ?? null, tasks);

  return (
    <div className="space-y-5">
      {/* Project Banner with Traceability Anchor link */}
      <div className="flex flex-col lg:flex-row lg:items-center justify-between gap-4 rounded-lg border border-[#1C1C21] bg-[#0E0E11] p-5">
        <div className="space-y-2">
          <div className="flex items-center gap-2 flex-wrap">
            <Badge variant="default" className="font-mono text-[11px]">
              {project?.key || "PROJECT"}
            </Badge>
            {project?.teamId && (
              <Badge
                variant="outline"
                className="text-[11px] font-mono text-sky-300 border-sky-500/30 bg-sky-950/20 gap-1 py-0.5 px-2"
              >
                <Users className="h-3 w-3 text-sky-400" />
                {teams.find((t) => t.id === project.teamId)?.name || `Team ${project.teamId.slice(0, 8)}`}
              </Badge>
            )}
            <button
              type="button"
              onClick={() => setShowRequirementsPanel((prev) => !prev)}
              className="inline-flex items-center gap-1.5 rounded border border-[#26262C] bg-[#141418] px-2 py-0.5 text-[11px] font-mono text-zinc-200 hover:border-zinc-500 cursor-pointer"
              title="Toggle project requirements drawer"
            >
              <FileText className="h-3 w-3 text-sky-400" />
              <span>
                {requirementsState.status === "loading"
                  ? "Loading Requirements..."
                  : isRequirementsError
                    ? "Requirements Error"
                    : `${projectRequirements.length} Active Requirements`}
              </span>
            </button>
            <span className="text-xs text-zinc-500">Repositories:</span>
            {repositories && repositories.length > 0 ? (
              repositories.map((r: any) => {
                const repoId = r.repositoryId || r.id;
                const name = r.repositoryName || r.name || repoId;
                return (
                  <Badge
                    key={repoId}
                    variant="outline"
                    className="text-[11px] font-mono text-zinc-200 border-[#26262C] bg-[#141418] gap-1.5 py-0.5 px-2"
                  >
                    <FolderGit2 className="h-3 w-3 text-zinc-400" />
                    {name}
                    <button
                      type="button"
                      onClick={() => setPendingUnlinkRepo({ id: repoId, name })}
                      aria-label={`Unlink repository ${name}`}
                      className="text-zinc-500 hover:text-rose-400 ml-1 font-bold cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-rose-400 rounded-sm"
                      title="Unlink repository from project"
                    >
                      &times;
                    </button>
                  </Badge>
                );
              })
            ) : linkedRepo ? (
              <span className="font-mono text-zinc-200 text-xs">{linkedRepo}</span>
            ) : (
              <span className="text-zinc-500 italic text-xs">No repository linked</span>
            )}
          </div>
          <div className="flex items-center gap-2">
            <h1 className="text-lg font-semibold tracking-tight text-zinc-100">
              {project?.name || "Project Details"}
            </h1>
            {canUserCreateTasks && project && (
              <button
                type="button"
                onClick={() => setShowEditProjectModal(true)}
                className="rounded p-1 text-zinc-500 hover:bg-zinc-800 hover:text-zinc-200"
                title="Edit or archive project"
                aria-label="Edit project settings"
              >
                <Pencil className="h-3.5 w-3.5" />
              </button>
            )}
            {liveConnected && (
              <Badge variant="success" className="text-[10px]">
                <Radio className="mr-1 h-2.5 w-2.5 animate-pulse" />
                LIVE
              </Badge>
            )}
          </div>
          <p className="text-xs text-zinc-400 max-w-2xl">
            {project?.description || "Sprint task execution board linked deterministically to engineering requirements."}
          </p>
        </div>

        <div className="flex items-center gap-2 flex-wrap">
          <Button
            variant="outline"
            size="sm"
            disabled={!canUserCreateTasks}
            title={!canUserCreateTasks ? "Read-only role cannot create tasks" : undefined}
            onClick={() => {
              taskIdemKeyRef.current = null;
              setShowTaskModal(true);
            }}
            className="gap-1.5 h-8 px-3 text-xs disabled:opacity-50"
          >
            <Plus className="h-3.5 w-3.5" />
            Add Task
          </Button>
          <Button
            variant="outline"
            size="sm"
            onClick={() => {
              reqIdemKeyRef.current = null;
              setShowReqModal(true);
            }}
            className="gap-1.5 h-8 px-3 text-xs"
          >
            <Plus className="h-3.5 w-3.5" />
            Add Requirement
          </Button>
          <Button
            variant="outline"
            size="sm"
            onClick={handleOpenRepoModal}
            className="gap-1.5 h-8 px-3 text-xs"
          >
            <FolderGit2 className="h-3.5 w-3.5 text-zinc-400" />
            Link Repository
          </Button>
          <Link href={`/projects/${rawProjectId}/traceability`}>
            <Button variant="outline" size="sm" className="gap-1.5 h-8 px-3 text-xs">
              <Layers className="h-3.5 w-3.5 text-zinc-400" />
              Traceability Matrix
            </Button>
          </Link>
          <Link href={`/ai-insights`}>
            <Button variant="default" size="sm" className="gap-1.5 h-8 px-3 text-xs">
              <Sparkles className="h-3.5 w-3.5" />
              AI Engineering Health
              <ArrowRight className="h-3 w-3" />
            </Button>
          </Link>
        </div>
      </div>

      {/* Global Success Notification banner */}
      {notification && (
        <div className="flex items-center gap-2 rounded-md border border-emerald-500/30 bg-emerald-950/30 p-3 text-xs text-emerald-300">
          <CheckCircle2 className="h-4 w-4 shrink-0 text-emerald-400" />
          <span>{notification}</span>
        </div>
      )}

      {/* Global error banner if action failed */}
      {error && (
        <div className="flex items-center gap-2 rounded-md border border-rose-500/30 bg-rose-950/30 p-3 text-xs text-rose-300">
          <AlertCircle className="h-4 w-4 shrink-0 text-rose-400" />
          <span>{error}</span>
        </div>
      )}

      {rawProjectId && (
        <div className="space-y-3">
          <SprintManagerPanel
            sprints={sprints}
            milestones={milestones}
            analytics={analytics}
            activeScope={boardScope}
            canManage={canUserCreateTasks}
            onSelectScope={setBoardScope}
            onCreateSprint={async (data) => {
              const created = await apiClient.createSprint<Sprint>(rawProjectId, data);
              setSprints((prev) => [created, ...prev]);
              showNotification(`✓ Created sprint ${created.name}`);
            }}
            onStartSprint={async (sprintId) => {
              const started = await apiClient.startSprint<Sprint>(sprintId);
              setSprints((prev) => prev.map((s) => (s.id === sprintId ? started : s)));
              showNotification(`✓ Started sprint ${started.name}`);
            }}
            onCompleteSprint={async (sprintId, nextSprintId) => {
              const completed = await apiClient.completeSprint<Sprint>(sprintId, nextSprintId);
              setSprints((prev) => prev.map((s) => (s.id === sprintId ? completed : s)));
              const rolled = computeSprintRolloverState(tasks, sprintId, nextSprintId);
              setTasks(rolled.updatedTasks);
              void loadExpansionMetadata(rawProjectId);
              showNotification(
                `✓ Completed sprint (${completed.rolledOverCount ?? rolled.rolledOverCount} unfinished rolled over)`
              );
            }}
            onCreateMilestone={async (data) => {
              const created = await apiClient.createMilestone<Milestone>(rawProjectId, data);
              setMilestones((prev) => [...prev, created]);
              showNotification(`✓ Created milestone ${created.title}`);
            }}
          />

          <ProjectFiltersBar
            filters={filters}
            labels={labels}
            members={membersState.members}
            sprints={sprints}
            selectedCount={selectedTaskIds.length}
            isExporting={isExporting}
            isBulkUpdating={isBulkUpdating}
            onFiltersChange={setFilters}
            onResetFilters={() => setFilters({})}
            onBulkUpdate={handleBulkUpdate}
            onClearSelection={() => setSelectedTaskIds([])}
            onExport={handleExportTasks}
            onOpenWorkflowSettings={() => setShowWorkflowModal(true)}
          />
        </div>
      )}

      {/* Discoverable Project-Scoped Requirements List/Drawer (keeps Kanban columns task-only) */}
      {showRequirementsPanel && (
        <div className="rounded-lg border border-[#26262C] bg-[#0E0E11] p-4 space-y-3">
          <div className="flex items-center justify-between border-b border-[#1C1C21] pb-2.5">
            <div className="flex items-center gap-2">
              <FileText className="h-4 w-4 text-sky-400" />
              <h2 className="text-xs font-semibold uppercase tracking-wider text-zinc-200 font-mono">
                Active Requirements ({projectRequirements.length})
              </h2>
            </div>
            <div className="flex items-center gap-2">
              <Button
                type="button"
                variant="outline"
                size="sm"
                onClick={() => setShowReqModal(true)}
                className="h-7 px-2.5 text-[11px] gap-1 border-[#26262C]"
              >
                <Plus className="h-3 w-3" />
                Add Requirement
              </Button>
              <button
                type="button"
                onClick={() => setShowRequirementsPanel(false)}
                className="p-1 text-zinc-400 hover:text-zinc-100 cursor-pointer"
                aria-label="Close requirements panel"
              >
                <X className="h-3.5 w-3.5" />
              </button>
            </div>
          </div>

          {isRequirementsError ? (
            <div className="p-4 rounded border border-rose-500/30 bg-rose-950/20 flex items-center justify-between gap-2 text-xs text-rose-300">
              <span>{requirementsState.errorMessage || "Could not load requirements."}</span>
              <Button
                type="button"
                variant="outline"
                size="sm"
                onClick={() => rawProjectId && void loadProjectRequirements(rawProjectId)}
                className="h-7 px-2.5 text-[11px] border-rose-500/40"
              >
                Retry Requirements
              </Button>
            </div>
          ) : projectRequirements.length === 0 ? (
            <div className="p-4 text-center rounded border border-dashed border-[#26262C] text-xs text-zinc-500">
              No saved requirements yet for this project. Click &ldquo;Add Requirement&rdquo; to create one.
            </div>
          ) : (
            <div className="grid grid-cols-1 md:grid-cols-2 gap-2.5">
              {projectRequirements.map((req) => (
                <div
                  key={req.id || req.identifier}
                  className="rounded-md border border-[#1C1C21] bg-[#141418] p-3 flex items-start justify-between gap-3"
                >
                  <div className="space-y-1 min-w-0">
                    <div className="flex items-center gap-2 flex-wrap">
                      <Badge variant="outline" className="font-mono text-[10px] text-zinc-200 border-[#26262C]">
                        {req.identifier}
                      </Badge>
                      <Badge variant="secondary" className="font-mono text-[9px]">
                        {req.status}
                      </Badge>
                    </div>
                    <p className="text-xs font-medium text-zinc-100 truncate">{req.title}</p>
                    {req.description && (
                      <p className="text-[11px] text-zinc-400 line-clamp-1">{req.description}</p>
                    )}
                  </div>
                  <div className="flex items-center gap-2 shrink-0">
                    <span className="text-[10px] font-mono text-zinc-400 border border-[#26262C] rounded px-1.5 py-0.5 bg-[#0E0E11]">
                      {req.linkedTaskCount === 0
                        ? "0 tasks"
                        : `${req.linkedTaskCount} task${req.linkedTaskCount === 1 ? "" : "s"}`}
                    </span>
                    {canUserCreateTasks && (
                      <button
                        type="button"
                        onClick={() => setEditingRequirement(req)}
                        className="rounded p-1 text-zinc-500 hover:bg-zinc-800 hover:text-zinc-200"
                        title="Edit or archive specification"
                        aria-label={`Edit ${req.identifier}`}
                      >
                        <Pencil className="h-3 w-3" />
                      </button>
                    )}
                  </div>
                </div>
              ))}
            </div>
          )}
        </div>
      )}

      {/* Kanban Board Columns */}
      {isTasksError ? (
        <div className="rounded-lg border border-rose-500/30 bg-rose-950/20 p-5 flex items-center justify-between gap-3 text-xs text-rose-200">
          <span>{tasksState.errorMessage || "Could not load project tasks."}</span>
          <Button
            type="button"
            variant="outline"
            size="sm"
            onClick={() => rawProjectId && void loadProjectTasks(rawProjectId)}
            className="h-8 text-xs border-rose-500/40"
          >
            Retry Tasks
          </Button>
        </div>
      ) : (
        <>
          {tasksState.status === "loading" && tasks.length === 0 && (
            <div className="flex items-center gap-2 rounded-md border border-[#26262C] bg-[#0E0E11] px-3 py-2 text-xs text-zinc-400 font-mono">
              <Loader2 className="h-3.5 w-3.5 animate-spin text-zinc-400" />
              <span>Loading board tasks...</span>
            </div>
          )}
          <div className={`grid grid-cols-1 md:grid-cols-2 ${visibleColumns.length > 4 ? "xl:grid-cols-5" : "xl:grid-cols-4"} gap-3.5`}>
            {visibleColumns.map((col) => {
              const colTasks = filteredBoardTasks.filter((t) => t.status === col.id);
              const wipExceeded = col.wipLimit != null && colTasks.length > col.wipLimit;

              return (
                <div
                  key={col.id}
                  onDragOver={(e) => {
                    if (draggingTaskId) e.preventDefault();
                  }}
                  onDrop={(e) => {
                    e.preventDefault();
                    void handleCardDropOnColumn(col.id, colTasks.length);
                  }}
                  className={`flex flex-col rounded-lg border ${wipExceeded ? "border-amber-500/50" : col.borderColor} bg-[#0E0E11] p-3 min-h-[480px]`}
                >
                  {/* Column Header */}
                  <div className="flex items-center justify-between pb-2.5 border-b border-[#1C1C21] mb-3">
                    <div className="flex items-center gap-2">
                      <span className={`h-2 w-2 rounded-full ${col.dotColor}`} />
                      <h3 className="text-[11px] font-mono font-semibold uppercase tracking-wider text-zinc-300">
                        {col.label}
                      </h3>
                    </div>
                    <span
                      className={`flex h-5 min-w-[20px] items-center justify-center rounded border px-1.5 text-[11px] font-mono tabular-nums ${wipExceeded
                        ? "border-amber-500/40 bg-amber-950/30 text-amber-300"
                        : "border-[#26262C] bg-[#141418] text-zinc-400"
                        }`}
                    >
                      {col.wipLimit != null ? `${colTasks.length}/${col.wipLimit}` : colTasks.length}
                    </span>
                  </div>

                  {/* Task Cards */}
                  <div className="flex-1 space-y-2.5">
                    {colTasks.map((task, idx) => (
                      <div
                        key={task.id}
                        draggable={canUserCreateTasks}
                        onDragStart={() => setDraggingTaskId(task.id)}
                        onDragEnd={() => setDraggingTaskId(null)}
                        onDragOver={(e) => {
                          if (draggingTaskId) e.preventDefault();
                        }}
                        onDrop={(e) => {
                          e.preventDefault();
                          e.stopPropagation();
                          void handleCardDropOnColumn(col.id, idx);
                        }}
                        className="rounded-md border border-[#1C1C21] bg-[#141418] p-3 hover:border-[#32323A] hover:bg-[#17171C] transition-colors space-y-2"
                      >
                        {/* Header: Key & Priority */}
                        <div className="flex items-center justify-between gap-1.5">
                          <div className="flex items-center gap-1.5">
                            <input
                              type="checkbox"
                              checked={selectedTaskIds.includes(task.id)}
                              onChange={(e) =>
                                setSelectedTaskIds((prev) =>
                                  e.target.checked
                                    ? [...prev, task.id]
                                    : prev.filter((id) => id !== task.id)
                                )
                              }
                              aria-label={`Select ${task.taskKey}`}
                              className="h-3 w-3 rounded border-[#26262C] bg-[#09090B]"
                            />
                            <button
                              type="button"
                              onClick={() => setDrawerTask(task)}
                              className="font-mono text-[11px] font-medium text-zinc-300 hover:text-white hover:underline tabular-nums cursor-pointer"
                            >
                              {task.taskKey}
                            </button>
                          </div>
                          <div className="flex items-center gap-1">
                            {task.taskType && task.taskType !== "TASK" && (
                              <Badge variant="outline" className="text-[9px] font-mono px-1 py-0">
                                {task.taskType}
                              </Badge>
                            )}
                            <Badge
                              variant={
                                task.priority === "CRITICAL"
                                  ? "destructive"
                                  : task.priority === "HIGH"
                                    ? "warning"
                                    : "secondary"
                              }
                              className="text-[10px] font-mono px-1.5 py-0"
                            >
                              {task.priority}
                            </Badge>
                          </div>
                        </div>

                        {/* Title */}
                        <button
                          type="button"
                          onClick={() => setDrawerTask(task)}
                          className="block w-full text-left text-xs font-medium text-zinc-100 leading-snug hover:text-white cursor-pointer"
                        >
                          {task.title}
                        </button>

                        {(task.labels && task.labels.length > 0) || task.storyPoints != null || (task.subtaskTotal ?? 0) > 0 || task.dueDate ? (
                          <div className="flex flex-wrap items-center gap-1 text-[10px] font-mono">
                            {(task.labels || []).map((lbl) => (
                              <span
                                key={lbl.id}
                                className="inline-flex items-center gap-1 rounded border border-[#26262C] bg-[#0E0E11] px-1.5 py-0 text-zinc-300"
                              >
                                <span
                                  className="h-1.5 w-1.5 rounded-full"
                                  style={{ backgroundColor: lbl.color || "#64748b" }}
                                />
                                {lbl.name}
                              </span>
                            ))}
                            {task.storyPoints != null && (
                              <span className="rounded bg-[#0E0E11] border border-[#26262C] px-1 text-zinc-400">
                                {task.storyPoints}pt
                              </span>
                            )}
                            {(task.subtaskTotal ?? 0) > 0 && (
                              <span className="rounded bg-[#0E0E11] border border-[#26262C] px-1 text-zinc-400">
                                {task.subtaskDone ?? 0}/{task.subtaskTotal} sub
                              </span>
                            )}
                            {task.dueDate && (
                              <span
                                className={`rounded border px-1 ${todayEpochMs !== null && task.status !== "DONE" && Date.parse(task.dueDate) < todayEpochMs
                                  ? "border-rose-500/30 bg-rose-950/30 text-rose-300"
                                  : "border-[#26262C] bg-[#0E0E11] text-zinc-400"
                                  }`}
                              >
                                {task.dueDate.slice(0, 10)}
                              </span>
                            )}
                          </div>
                        ) : null}

                        {/* Requirement Pill */}
                        {task.requirementKey && (
                          <div className="flex items-center gap-1.5 text-[11px] text-zinc-400 font-mono">
                            <Tag className="h-3 w-3 text-zinc-500" />
                            <span>Bound:</span>
                            <span className="text-zinc-200 font-medium">{task.requirementKey}</span>
                          </div>
                        )}

                        {/* PR & Assignee */}
                        <div className="flex items-center justify-between pt-2 border-t border-[#1C1C21] text-[11px] text-zinc-400">
                          {task.linkedPrNumber ? (
                            <Link
                              href={`/ai-insights?pr=${task.linkedPrNumber}`}
                              className="flex items-center gap-1 font-mono text-zinc-200 hover:text-white hover:underline transition-colors tabular-nums"
                              title="Open in AI Engineering Health"
                            >
                              <GitPullRequest className="h-3 w-3 text-emerald-400" />
                              #{task.linkedPrNumber}
                              <ArrowRight className="h-2.5 w-2.5 opacity-60" />
                            </Link>
                          ) : (
                            <span className="text-zinc-600 font-mono text-[10px]">No PR yet</span>
                          )}

                          <MemberPicker
                            mode="inline"
                            membersState={membersState}
                            value={task.assigneeId || ""}
                            currentAssigneeName={resolveTaskAssigneeLabel(task, membersState.members)}
                            isSaving={assigningTaskId === task.id}
                            ariaLabel={`Assign ${task.taskKey}`}
                            onChange={(nextUserId) => handleAssignTask(task.id, nextUserId, task.version)}
                            onRetry={() => rawProjectId && loadAssignableMembers(rawProjectId)}
                          />
                        </div>

                        {/* Quick Move Trigger */}
                        <div className="flex items-center justify-end gap-1 pt-1 flex-wrap">
                          {col.id !== "TODO" && (
                            <button
                              type="button"
                              onClick={() => moveTask(task.id, "TODO")}
                              className="text-[10px] font-mono text-zinc-500 hover:text-zinc-200 px-1.5 py-0.5 rounded hover:bg-[#1F1F26] cursor-pointer"
                              title="Move to Todo"
                            >
                              &larr; Todo
                            </button>
                          )}
                          {col.id !== "IN_PROGRESS" && (
                            <button
                              type="button"
                              onClick={() => moveTask(task.id, "IN_PROGRESS")}
                              className="text-[10px] font-mono text-sky-400 hover:text-sky-300 px-1.5 py-0.5 rounded hover:bg-sky-950/30 cursor-pointer"
                              title="Move to In Progress"
                            >
                              {col.id === "TODO" ? "Progress \u2192" : "\u2190 Progress"}
                            </button>
                          )}
                          {col.id !== "IN_REVIEW" && (
                            <button
                              type="button"
                              onClick={() => moveTask(task.id, "IN_REVIEW")}
                              className="text-[10px] font-mono text-amber-400 hover:text-amber-300 px-1.5 py-0.5 rounded hover:bg-amber-950/30 cursor-pointer"
                              title="Move to In Review"
                            >
                              {col.id === "DONE" ? "\u2190 Review" : "Review \u2192"}
                            </button>
                          )}
                          {col.id !== "DONE" && (
                            <button
                              type="button"
                              onClick={() => moveTask(task.id, "DONE")}
                              className="text-[10px] font-mono text-emerald-400 hover:text-emerald-300 px-1.5 py-0.5 rounded hover:bg-emerald-950/30 cursor-pointer"
                              title="Mark Done"
                            >
                              Done &check;
                            </button>
                          )}
                        </div>
                      </div>
                    ))}

                    {colTasks.length === 0 && (
                      <div className="flex h-28 items-center justify-center rounded-md border border-dashed border-[#26262C] text-xs text-zinc-600">
                        {tasksState.status === "loading" ? "Loading tasks..." : "No tasks in this stage"}
                      </div>
                    )}
                  </div>
                </div>
              );
            })}
          </div>
        </>
      )}

      {rawProjectId && (
        <div className="space-y-4">
          <DoraMetricsDashboard projectId={rawProjectId} refreshSignal={doraRefreshTick} />
          <ReleaseTimeline
            projectId={rawProjectId}
            canManage={canUserCreateTasks}
            onDataChanged={() => setDoraRefreshTick((n) => n + 1)}
          />
        </div>
      )}

      {/* Create Task Modal */}
      <Dialog open={showTaskModal} onOpenChange={setShowTaskModal}>
        <DialogHeader>
          <div className="flex items-center justify-between w-full">
            <div>
              <DialogTitle>Add Engineering Task</DialogTitle>
              <DialogDescription>
                Assign work linked directly to a verified specification requirement.
              </DialogDescription>
            </div>
            <DialogClose onClose={() => setShowTaskModal(false)} />
          </div>
        </DialogHeader>

        <form onSubmit={handleCreateTask} className="space-y-4 mt-4">
          <div className="grid grid-cols-2 gap-3">
            <div className="space-y-1">
              <label htmlFor="proj-task-key" className="text-xs font-medium text-zinc-300">Task Key</label>
              <Input
                id="proj-task-key"
                placeholder="e.g. TASK-101"
                value={taskKey}
                onChange={(e) => {
                  taskIdemKeyRef.current = null;
                  setTaskKey(e.target.value.toUpperCase());
                }}
              />
            </div>
            <div className="space-y-1">
              <label htmlFor="proj-task-req" className="text-xs font-medium text-zinc-300">Bound Requirement</label>
              <select
                id="proj-task-req"
                aria-label="Bound Requirement"
                value={selectedReqId}
                onChange={(e) => {
                  hasExplicitReqSelectionRef.current = true;
                  taskIdemKeyRef.current = null;
                  setSelectedReqId(e.target.value);
                }}
                className="h-9 w-full rounded-md border border-[#26262C] bg-[#09090B] px-3 text-xs text-zinc-100 focus:outline-none focus:ring-1 focus:ring-zinc-400"
              >
                <option value="">None (Standalone)</option>
                {requirements.map((req) => (
                  <option key={req.id} value={req.id}>
                    {req.identifier || req.reqKey || "REQ"}: {req.title}
                  </option>
                ))}
              </select>
              {isRequirementsError && (
                <button
                  type="button"
                  onClick={() => rawProjectId && void loadProjectRequirements(rawProjectId)}
                  className="text-[11px] text-rose-400 underline cursor-pointer"
                >
                  Retry loading requirements
                </button>
              )}
            </div>
          </div>

          <div className="space-y-1">
            <label htmlFor="proj-task-summary" className="text-xs font-medium text-zinc-300">Task Summary</label>
            <Input
              id="proj-task-summary"
              placeholder="e.g. Implement OAuth2 token revocation filter"
              value={taskTitle}
              onChange={(e) => {
                taskIdemKeyRef.current = null;
                setTaskTitle(e.target.value);
              }}
              required
            />
          </div>

          <div className="grid grid-cols-2 gap-3">
            <div className="space-y-1">
              <label htmlFor="proj-task-priority" className="text-xs font-medium text-zinc-300">Priority</label>
              <select
                id="proj-task-priority"
                aria-label="Task Priority"
                value={priority}
                onChange={(e) => {
                  taskIdemKeyRef.current = null;
                  setPriority(e.target.value as TaskPriority);
                }}
                className="h-9 w-full rounded-md border border-[#26262C] bg-[#09090B] px-3 text-xs text-zinc-100 focus:outline-none focus:ring-1 focus:ring-zinc-400"
              >
                <option value="LOW">LOW</option>
                <option value="MEDIUM">MEDIUM</option>
                <option value="HIGH">HIGH</option>
                <option value="CRITICAL">CRITICAL</option>
              </select>
            </div>
            <div className="space-y-1">
              <label className="text-xs font-medium text-zinc-300">Assignee</label>
              <MemberPicker
                mode="create"
                membersState={membersState}
                value={assignee}
                onChange={(val) => {
                  taskIdemKeyRef.current = null;
                  setAssignee(val);
                }}
                onRetry={() => rawProjectId && loadAssignableMembers(rawProjectId)}
                ariaLabel="Task Assignee"
              />
            </div>
          </div>

          {error && (
            <div className="flex items-center gap-2 rounded-md border border-rose-500/30 bg-rose-950/30 p-2.5 text-xs text-rose-300">
              <AlertCircle className="h-4 w-4 shrink-0 text-rose-400" />
              <span>{error}</span>
            </div>
          )}

          <DialogFooter>
            <Button
              type="button"
              variant="outline"
              size="sm"
              onClick={() => setShowTaskModal(false)}
            >
              Cancel
            </Button>
            <Button type="submit" variant="default" size="sm" disabled={!taskTitle || isSubmitting}>
              {isSubmitting ? (
                <>
                  <Loader2 className="h-3.5 w-3.5 animate-spin mr-1.5" />
                  Creating...
                </>
              ) : (
                "Create Task"
              )}
            </Button>
          </DialogFooter>
        </form>
      </Dialog>

      {/* Create Requirement Modal */}
      <Dialog open={showReqModal} onOpenChange={setShowReqModal}>
        <DialogHeader>
          <div className="flex items-center justify-between w-full">
            <div>
              <DialogTitle>Add Specification Requirement</DialogTitle>
              <DialogDescription>
                Define an engineering requirement to anchor tasks, test cases, and traceability.
              </DialogDescription>
            </div>
            <DialogClose onClose={() => setShowReqModal(false)} />
          </div>
        </DialogHeader>

        <form onSubmit={handleCreateRequirement} className="space-y-4 mt-4">
          <div className="space-y-1">
            <label className="text-xs font-medium text-zinc-300">Requirement Key</label>
            <Input
              placeholder="e.g. REQ-AUTH-01"
              value={reqIdentifier}
              onChange={(e) => {
                reqIdemKeyRef.current = null;
                setReqIdentifier(e.target.value.toUpperCase());
              }}
            />
          </div>

          <div className="space-y-1">
            <label className="text-xs font-medium text-zinc-300">Title</label>
            <Input
              placeholder="e.g. Support Multi-Tenant OAuth2 Token Revocation"
              value={reqTitle}
              onChange={(e) => {
                reqIdemKeyRef.current = null;
                setReqTitle(e.target.value);
              }}
              required
            />
          </div>

          <div className="space-y-1">
            <label className="text-xs font-medium text-zinc-300">Specification Description</label>
            <textarea
              placeholder="Detailed description of the requirement and acceptance criteria..."
              value={reqDescription}
              onChange={(e) => {
                reqIdemKeyRef.current = null;
                setReqDescription(e.target.value);
              }}
              rows={3}
              className="w-full rounded-md border border-[#26262C] bg-[#09090B] p-2.5 text-xs text-zinc-100 placeholder-zinc-500 focus:outline-none focus:ring-1 focus:ring-zinc-400"
              required
            />
          </div>

          {error && (
            <div className="flex items-center gap-2 rounded-md border border-rose-500/30 bg-rose-950/30 p-2.5 text-xs text-rose-300">
              <AlertCircle className="h-4 w-4 shrink-0 text-rose-400" />
              <span>{error}</span>
            </div>
          )}

          <DialogFooter>
            <Button
              type="button"
              variant="outline"
              size="sm"
              onClick={() => setShowReqModal(false)}
            >
              Cancel
            </Button>
            <Button type="submit" variant="default" size="sm" disabled={!reqTitle.trim() || isSubmittingReq}>
              {isSubmittingReq ? (
                <>
                  <Loader2 className="h-3.5 w-3.5 animate-spin mr-1.5" />
                  Creating...
                </>
              ) : (
                "Create Requirement"
              )}
            </Button>
          </DialogFooter>
        </form>
      </Dialog>

      {/* Link Repository Modal */}
      <Dialog open={showRepoModal} onOpenChange={setShowRepoModal}>
        <DialogHeader>
          <div className="flex items-center justify-between w-full">
            <div>
              <DialogTitle>Link Repository to Project</DialogTitle>
              <DialogDescription>
                Associate a source control repository to track commits, PRs, and AI insights.
              </DialogDescription>
            </div>
            <DialogClose onClose={() => setShowRepoModal(false)} />
          </div>
        </DialogHeader>

        <form onSubmit={handleLinkRepo} className="space-y-4 mt-4">
          <div className="space-y-1">
            <label htmlFor="proj-link-repo-select" className="text-xs font-medium text-zinc-300">Connected Repository</label>
            {isLoadingAvailableRepos ? (
              <div className="flex items-center gap-2 p-3 text-xs text-zinc-400">
                <Loader2 className="h-4 w-4 animate-spin text-zinc-400" />
                Loading connected repositories...
              </div>
            ) : availableRepos.length > 0 ? (
              <select
                id="proj-link-repo-select"
                aria-label="Connected Repository"
                value={selectedRepoToLink}
                onChange={(e) => {
                  linkRepoIdemKeyRef.current = null;
                  setSelectedRepoToLink(e.target.value);
                }}
                className="h-9 w-full rounded-md border border-[#26262C] bg-[#09090B] px-3 text-xs text-zinc-100 focus:outline-none focus:ring-1 focus:ring-zinc-400"
                required
              >
                <option value="">Select a repository to link...</option>
                {availableRepos.map((repo) => {
                  const isCurrentlyLinked = repositories.some(
                    (r) => r.repositoryId === repo.id || r.id === repo.id || r.repositoryName === (repo.fullName || repo.name)
                  );
                  return (
                    <option key={repo.id} value={repo.id}>
                      {repo.fullName || repo.name}
                      {isCurrentlyLinked ? " (Currently Linked)" : ""}
                    </option>
                  );
                })}
              </select>
            ) : (
              <div className="p-3 rounded-md border border-dashed border-[#26262C] text-xs text-zinc-500 text-center">
                No connected repositories found. Connect a GitHub repository first.
              </div>
            )}
          </div>

          {error && (
            <div className="flex items-center gap-2 rounded-md border border-rose-500/30 bg-rose-950/30 p-2.5 text-xs text-rose-300">
              <AlertCircle className="h-4 w-4 shrink-0 text-rose-400" />
              <span>{error}</span>
            </div>
          )}

          <DialogFooter>
            <Button
              type="button"
              variant="outline"
              size="sm"
              onClick={() => setShowRepoModal(false)}
            >
              Cancel
            </Button>
            <Button type="submit" variant="default" size="sm" disabled={!selectedRepoToLink || isSubmittingRepo}>
              {isSubmittingRepo ? (
                <>
                  <Loader2 className="h-3.5 w-3.5 animate-spin mr-1.5" />
                  Linking...
                </>
              ) : (
                "Link Repository"
              )}
            </Button>
          </DialogFooter>
        </form>
      </Dialog>

      {rawProjectId && (
        <TaskDetailDrawer
          open={Boolean(drawerTask)}
          task={drawerTask}
          projectId={rawProjectId}
          allTasks={tasks}
          sprints={sprints}
          milestones={milestones}
          labels={labels}
          membersState={membersState}
          currentUserId={user?.id ?? null}
          onClose={() => setDrawerTask(null)}
          onTaskSaved={(updated) => {
            setTasks((prev) => applyTaskPatchOptimistic(prev, updated.id, updated));
            setDrawerTask(updated);
            if (updated.wipWarning) showNotification(`⚠ ${updated.wipWarning}`);
            else showNotification(`✓ Saved ${updated.taskKey}`);
          }}
          onTaskDeleted={(deletedId) => {
            setTasks((prev) => prev.filter((t) => t.id !== deletedId));
            setDrawerTask(null);
            showNotification("✓ Archived work item");
          }}
          onSubtaskCreated={(created) => {
            setTasks((prev) => [...prev, created]);
            showNotification(`✓ Created sub-item ${created.taskKey}`);
          }}
          onLabelCreated={(created) => setLabels((prev) => [...prev, created])}
          onRetryMembers={() => void loadAssignableMembers(rawProjectId)}
        />
      )}

      <WorkflowColumnsModal
        open={showWorkflowModal}
        columns={
          workflowColumns.length > 0
            ? workflowColumns
            : COLUMNS.map((c, idx) => ({
              id: c.id,
              projectId: rawProjectId || "",
              statusKey: c.id,
              displayName: c.label,
              position: idx,
              wipLimit: null,
              isTerminal: c.id === "DONE",
              currentCount: 0,
              wipExceeded: false,
            }))
        }
        onOpenChange={setShowWorkflowModal}
        onSave={async (cols) => {
          if (!rawProjectId) return;
          const saved = await apiClient.updateProjectWorkflow<WorkflowColumn[]>(rawProjectId, cols);
          setWorkflowColumns(saved);
          showNotification("✓ Updated workflow columns");
        }}
      />

      <ProjectEditModal
        open={showEditProjectModal}
        project={project}
        onOpenChange={setShowEditProjectModal}
        onSave={async (id, data) => {
          const updated = await apiClient.updateProject<Project>(id, data);
          setProject(updated);
          showNotification(`✓ Updated project ${updated.name}`);
        }}
        onArchive={async (id) => {
          await apiClient.deleteProject(id);
          workspaceCache.invalidateScope({ workspaceId: activeWorkspace?.id });
          router.push("/projects");
        }}
      />

      <RequirementEditModal
        open={Boolean(editingRequirement)}
        requirement={editingRequirement}
        onOpenChange={(o) => !o && setEditingRequirement(null)}
        onSave={async (reqId, data) => {
          const updated = await apiClient.updateRequirement<Requirement>(reqId, data);
          setRequirements((prev) => prev.map((r) => (r.id === reqId ? updated : r)));
          showNotification("✓ Updated specification");
        }}
        onDelete={async (reqId) => {
          await apiClient.deleteRequirement(reqId);
          setRequirements((prev) => prev.filter((r) => r.id !== reqId));
          showNotification("✓ Archived specification");
        }}
      />

      <ConfirmDialog
        open={Boolean(pendingUnlinkRepo)}
        onOpenChange={(open) => {
          if (!open && !isUnlinkingRepo) setPendingUnlinkRepo(null);
        }}
        onConfirm={async () => {
          if (!pendingUnlinkRepo) return;
          await handleUnlinkRepo(pendingUnlinkRepo.id, pendingUnlinkRepo.name);
        }}
        title="Unlink repository?"
        description={
          pendingUnlinkRepo
            ? `Unlink "${pendingUnlinkRepo.name}" from ${project?.name || "this project"}? The repository will remain connected to your workspace.`
            : ""
        }
        confirmLabel="Unlink repository"
        variant="destructive"
        isPending={isUnlinkingRepo}
      />
    </div>
  );
}

export default function ProjectDetailPage() {
  return (
    <Suspense fallback={<PageSkeleton />}>
      <ProjectDetailContent />
    </Suspense>
  );
}
