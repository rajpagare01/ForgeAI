import test from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";

const {
  createInitialMembersState,
  createInitialSectionState,
  executeWorkspaceScopedMembersLoad,
  executeWorkspaceScopedSectionLoad,
  executeProjectCreateWithOptionalLink,
  executeProjectLinkRetry,
  filterProjectRequirements,
  formatMemberOptionLabel,
  resolveBoardRequirementSelectionAfterRefresh,
  resolveTaskAssigneeLabel,
} = await import("../lib/project-board-helpers.ts");

const {
  initializeBacklogImportDraft,
  executeBacklogImport,
  resolveTargetRequirementForTask,
  updateDraftRequirementFields,
  updateDraftTaskFields,
} = await import("../lib/sprint-planner-helpers.ts");

// ---------------------------------------------------------------------------
// Issue 4: Unified member picker, stale workspace guard, and persisted assignee display
// ---------------------------------------------------------------------------

test("Issue 4: executeWorkspaceScopedMembersLoad distinguishes empty vs error and discards stale workspace responses", async () => {
  // 1. Authorized populated response
  const populated = await executeWorkspaceScopedMembersLoad({
    workspaceId: "ws-org-1",
    projectId: "proj-1",
    requestSeq: 1,
    fetcher: async () => ({
      projectId: "proj-1",
      workspaceId: "ws-org-1",
      organizationId: "org-1",
      teamId: null,
      canAssign: true,
      canCreateTasks: true,
      members: [
        {
          userId: "user-dev-1",
          displayName: "Dana Dev",
          username: "dana",
          email: "dana@forge.ai",
          role: "DEVELOPER",
          teamRole: null,
        },
      ],
    }),
    isCurrentRequest: (wsId, projId, seq) => wsId === "ws-org-1" && projId === "proj-1" && seq === 1,
  });

  assert.equal(populated.ignored, false);
  if (!populated.ignored) {
    assert.equal(populated.state.status, "ready");
    assert.equal(populated.state.canAssign, true);
    assert.equal(formatMemberOptionLabel(populated.state.members[0]), "Dana Dev (DEVELOPER)");
  }

  // 2. Empty 200 response -> explicit "empty" state ("No eligible teammates")
  const emptyResult = await executeWorkspaceScopedMembersLoad({
    workspaceId: "ws-org-1",
    projectId: "proj-1",
    requestSeq: 2,
    fetcher: async () => ({
      projectId: "proj-1",
      workspaceId: "ws-org-1",
      organizationId: "org-1",
      canAssign: true,
      canCreateTasks: true,
      members: [],
    }),
    isCurrentRequest: () => true,
  });
  assert.equal(emptyResult.ignored, false);
  if (!emptyResult.ignored) {
    assert.equal(emptyResult.state.status, "empty");
  }

  // 3. Error response -> explicit "error" state with message for Retry UI
  const errorResult = await executeWorkspaceScopedMembersLoad({
    workspaceId: "ws-org-1",
    projectId: "proj-1",
    requestSeq: 3,
    fetcher: async () => {
      throw new Error("Identity service unavailable");
    },
    isCurrentRequest: () => true,
  });
  assert.equal(errorResult.ignored, false);
  if (!errorResult.ignored) {
    assert.equal(errorResult.state.status, "error");
    assert.match(errorResult.state.errorMessage || "", /Identity service unavailable/);
  }

  // 4. Stale late response after workspace switch is ignored cleanly
  let currentWorkspace = "ws-org-1";
  let latestSeq = 4;
  let releaseDelayedFetch;
  const stalePromise = executeWorkspaceScopedMembersLoad({
    workspaceId: "ws-org-1",
    projectId: "proj-1",
    requestSeq: 4,
    fetcher: () =>
      new Promise((resolve) => {
        releaseDelayedFetch = () =>
          resolve({
            projectId: "proj-1",
            workspaceId: "ws-org-1",
            canAssign: true,
            canCreateTasks: true,
            members: [
              { userId: "stale-user", displayName: "Stale Member", role: "OWNER" },
            ],
          });
      }),
    isCurrentRequest: (wsId, _projId, seq) => wsId === currentWorkspace && seq === latestSeq,
  });

  currentWorkspace = "ws-personal-2";
  latestSeq = 5;
  releaseDelayedFetch();
  const staleOutcome = await stalePromise;
  assert.equal(staleOutcome.ignored, true);
  assert.equal(createInitialMembersState("ws-personal-2", null).status, "idle");
});

test("Issue 4: resolveTaskAssigneeLabel renders persisted assigneeName, never generic 'Assignee' placeholder", () => {
  assert.equal(
    resolveTaskAssigneeLabel({ assigneeId: "u-1", assigneeName: "Dana Dev" }),
    "Dana Dev"
  );
  // Even if an old response had bogus "Assignee", avoid emitting it when members or fallback exist
  assert.equal(
    resolveTaskAssigneeLabel(
      { assigneeId: "u-1", assigneeName: "Assignee" },
      [{ userId: "u-1", displayName: "Dana Dev", role: "DEVELOPER" }]
    ),
    "Dana Dev"
  );
  assert.equal(resolveTaskAssigneeLabel({ assigneeId: null, assigneeName: null }), "Unassigned");
});

// ---------------------------------------------------------------------------
// Issue 5: Discoverable saved requirements scoped to project including 0-task requirements
// ---------------------------------------------------------------------------

test("Issue 5: filterProjectRequirements scopes to active project and preserves zero-task saved requirements", () => {
  const reqs = [
    { id: "r1", projectId: "proj-a", identifier: "REQ-001", title: "Zero-Task Saved Requirement", status: "DRAFT" },
    { id: "r2", projectId: "proj-a", identifier: "REQ-002", title: "Linked Requirement", status: "APPROVED" },
    { id: "r3", projectId: "proj-b", identifier: "REQ-999", title: "Other Project Requirement", status: "DRAFT" },
  ];
  const tasks = [
    {
      id: "t1",
      projectId: "proj-a",
      requirementId: "r2",
      requirementKey: "REQ-002",
      taskKey: "PRJA-1",
      title: "Implement",
      status: "TODO",
      priority: "HIGH",
      updatedAt: "2026-12-01T00:00:00Z",
    },
  ];

  const scoped = filterProjectRequirements(reqs, "proj-a", tasks);
  assert.equal(scoped.length, 2);
  assert.deepEqual(
    scoped.map((r) => [r.identifier, r.title, r.linkedTaskCount]),
    [
      ["REQ-001", "Zero-Task Saved Requirement", 0],
      ["REQ-002", "Linked Requirement", 1],
    ]
  );
});

// ---------------------------------------------------------------------------
// Issue 6: Project creation preserves project on link failure and retry never duplicates project
// ---------------------------------------------------------------------------

test("Issue 6: failed repository link preserves created project and retry links existing project without duplicate create", async () => {
  let createCalls = 0;
  let linkCalls = 0;

  const firstAttempt = await executeProjectCreateWithOptionalLink({
    createPayload: { name: "Alpha Project", key: "ALPHA", workspaceId: "ws-1" },
    selectedRepo: { id: "repo-1", fullName: "rajpagare01/ForgeAI" },
    createProject: async (body) => {
      createCalls += 1;
      return { id: "proj-created-1", ...body, requirementCount: 0, taskCount: 0 };
    },
    linkRepository: async () => {
      linkCalls += 1;
      throw new Error("Repository link service unavailable");
    },
  });

  assert.equal(createCalls, 1);
  assert.equal(linkCalls, 1);
  assert.equal(firstAttempt.stage, "link_failed");
  assert.equal(firstAttempt.project?.id, "proj-created-1");
  // Must NOT claim linked before confirmation
  assert.equal(firstAttempt.project?.repositoryName, null);
  assert.equal(firstAttempt.pendingLink?.projectId, "proj-created-1");
  assert.equal(firstAttempt.pendingLink?.repositoryName, "rajpagare01/ForgeAI");
  assert.match(firstAttempt.errorMessage || "", /ALPHA was created, but linking repository rajpagare01\/ForgeAI failed/);

  // Retrying the link calls ONLY linkRepository on the saved project ID, never createProject again
  const retryOutcome = await executeProjectLinkRetry({
    pendingLink: firstAttempt.pendingLink,
    linkRepository: async (projectId, repositoryId, repositoryName) => {
      linkCalls += 1;
      assert.equal(projectId, "proj-created-1");
      assert.equal(repositoryId, "repo-1");
      return { repositoryName };
    },
  });

  assert.equal(createCalls, 1);
  assert.equal(linkCalls, 2);
  assert.equal(retryOutcome.ok, true);
  assert.equal(retryOutcome.repositoryName, "rajpagare01/ForgeAI");
  assert.equal(retryOutcome.pendingLink, null);
});

// ---------------------------------------------------------------------------
// UI page wiring verification across /projects and /projects/[projectId]
// ---------------------------------------------------------------------------

test("Issues 4, 5, 6: /projects, /projects/[projectId], and MemberPicker share consistent wiring without free-text assignee", () => {
  const projectsPage = fs.readFileSync(
    path.resolve(process.cwd(), "src/app/(dashboard)/projects/page.tsx"),
    "utf8"
  );
  const projectDetailPage = fs.readFileSync(
    path.resolve(process.cwd(), "src/app/(dashboard)/projects/[projectId]/page.tsx"),
    "utf8"
  );
  const memberPicker = fs.readFileSync(
    path.resolve(process.cwd(), "src/components/projects/MemberPicker.tsx"),
    "utf8"
  );

  // Shared MemberPicker in both create dialogs and inline Kanban cards; free-text placeholder removed
  assert.match(projectsPage, /<MemberPicker/);
  assert.match(projectDetailPage, /<MemberPicker/);
  assert.doesNotMatch(projectDetailPage, /placeholder="e\.g\. Lead Engineer"/);
  assert.doesNotMatch(projectDetailPage, /\?\s*"Assignee"\s*:/);

  // Inline reassignment targets backend endpoint
  assert.match(projectsPage, /\/api\/v1\/tasks\/\$\{taskId\}\/assignee/);
  assert.match(projectDetailPage, /\/api\/v1\/tasks\/\$\{taskId\}\/assignee/);

  // Discoverable project requirements drawer wired on both pages
  assert.match(projectsPage, /Active Requirements/);
  assert.match(projectsPage, /filterProjectRequirements/);
  assert.match(projectDetailPage, /Active Requirements/);
  assert.match(projectDetailPage, /filterProjectRequirements/);

  // Independent project creation and retry wired cleanly
  assert.match(projectsPage, /executeProjectCreateWithOptionalLink/);
  assert.match(projectsPage, /executeProjectLinkRetry/);
  assert.match(projectsPage, /handleRetryPendingRepoLink/);

  // MemberPicker handles empty vs error + Retry explicitly, and preserves missing persisted assignees
  assert.match(memberPicker, /No eligible teammates/);
  assert.match(memberPicker, /Could not load teammates/);
  assert.match(memberPicker, /Retry/);
  assert.match(memberPicker, /hasMissingPersistedAssignee/);
});

// ---------------------------------------------------------------------------
// Bug 1 & Bug 2: Sprint Planner requirement matching, collision safety, partial-import retry, and idempotency
// ---------------------------------------------------------------------------

test("Bug 1: Sprint Planner never falls back to another saved requirement when target fails, is missing, or collides", async () => {
  const initialDraft = initializeBacklogImportDraft(
    {
      project_key: "CORE",
      requirements: [
        { identifier: "REQ-001", title: "Auth Boundary", description: "Strict auth" },
        { identifier: "REQ-002", title: "Rate Limiter", description: "Limit bursts" },
      ],
      tasks: [
        {
          task_key: "CORE-101",
          requirement_identifier: "REQ-002",
          title: "Implement rate limiter",
          description: "Token bucket",
          priority: "HIGH",
        },
        {
          task_key: "CORE-102",
          requirement_identifier: "REQ-999",
          title: "Missing ref task",
          description: "Should stay skipped",
          priority: "MEDIUM",
        },
        {
          task_key: "CORE-103",
          requirement_identifier: "",
          title: "Blank ref task",
          description: "Not explicitly standalone yet",
          priority: "LOW",
        },
      ],
    },
    (p, i) => `k-${p}-${i}`
  );

  let reqBFails = true;
  const savedReqsOnServer = new Map();
  const savedTasksOnServer = [];

  const attempt1 = await executeBacklogImport({
    projectId: "proj-1",
    projectKey: "CORE",
    draft: initialDraft,
    existingBoardRequirements: [
      { id: "existing-req-001", identifier: "REQ-001", title: "Legacy Requirement Already On Board" },
    ],
    existingBoardTasks: [],
    createRequirement: async (_pid, body, idemKey) => {
      if (savedReqsOnServer.has(idemKey)) return savedReqsOnServer.get(idemKey);
      if (body.title === "Rate Limiter" && reqBFails) {
        throw new Error("Simulated transient error saving B");
      }
      const saved = { id: `saved-${body.identifier}`, ...body };
      savedReqsOnServer.set(idemKey, saved);
      return saved;
    },
    createTask: async (_pid, body) => {
      savedTasksOnServer.push(body);
      return { id: `saved-${body.taskKey}`, ...body };
    },
  });

  // Req A renamed from colliding REQ-001 -> REQ-002 and saved; Req B failed; NO task linked to A or existing board req!
  assert.equal(attempt1.counts.requirementsSaved, 1);
  assert.equal(attempt1.counts.requirementsFailed, 1);
  assert.equal(attempt1.counts.tasksSaved, 0);
  assert.equal(attempt1.counts.tasksSkipped, 3);
  assert.equal(attempt1.shouldCloseModal, false);
  assert.equal(savedTasksOnServer.length, 0);
  assert.equal(attempt1.draft.requirements[0].savedIdentifier, "REQ-002");
  assert.equal(attempt1.draft.requirements[0].savedId, "saved-REQ-002");
  assert.match(attempt1.draft.tasks[0].errorMessage || "", /failed to save/i);
  assert.match(attempt1.draft.tasks[1].errorMessage || "", /REQ-999.*does not exist/i);
  assert.match(attempt1.draft.tasks[2].errorMessage || "", /Standalone/i);

  // Even after fixing B, verify collision check: Task T (referencing B) links strictly to B (NOT A), and missing/blank stay skipped unless resolved/explicit standalone
  reqBFails = false;
  const editedDraft = updateDraftTaskFields(
    attempt1.draft,
    "draft-task-2",
    { explicitStandalone: true },
    () => "k-task-2-standalone"
  );
  const attempt2 = await executeBacklogImport({
    projectId: "proj-1",
    projectKey: "CORE",
    draft: updateDraftTaskFields(editedDraft, "draft-task-1", { targetDraftReqKey: "draft-req-0", targetRequirementRef: "REQ-001" }, () => "k-task-1-fixed"),
    existingBoardRequirements: [
      { id: "existing-req-001", identifier: "REQ-001", title: "Legacy Requirement Already On Board" },
      { id: "saved-REQ-002", identifier: "REQ-002", title: "Auth Boundary" },
    ],
    existingBoardTasks: [],
    createRequirement: async (_pid, body, idemKey) => {
      if (savedReqsOnServer.has(idemKey)) return savedReqsOnServer.get(idemKey);
      // B gets REQ-003 because REQ-002 was taken by A
      const saved = { id: `saved-B-${body.identifier}`, ...body };
      savedReqsOnServer.set(idemKey, saved);
      return saved;
    },
    createTask: async (_pid, body) => {
      savedTasksOnServer.push(body);
      return { id: `saved-${body.taskKey}`, ...body };
    },
  });

  // Req A was NOT recreated (`savedReqsOnServer` size == 2), T linked once to B, CORE-102 linked to renamed A (`saved-REQ-002`), CORE-103 created explicitly standalone (`undefined`)
  assert.equal(savedReqsOnServer.size, 2);
  assert.equal(attempt2.allConfirmedSaved, true);
  assert.equal(attempt2.shouldCloseModal, true);
  assert.equal(savedTasksOnServer.length, 3);
  assert.equal(savedTasksOnServer[0].taskKey, "CORE-101");
  assert.equal(savedTasksOnServer[0].requirementId, attempt2.draft.requirements[1].savedId);
  assert.equal(savedTasksOnServer[1].requirementId, "saved-REQ-002");
  assert.equal(savedTasksOnServer[2].requirementId, undefined);
});

test("Bug 1: ambiguous duplicate identifiers in generated draft stay skipped until disambiguated", () => {
  const dupDraft = initializeBacklogImportDraft({
    project_key: "DUP",
    requirements: [
      { identifier: "REQ-001", title: "First", description: "One" },
      { identifier: "REQ-001", title: "Second", description: "Two" },
    ],
    tasks: [
      {
        task_key: "DUP-1",
        requirement_identifier: "REQ-001",
        title: "Ambiguous child",
        description: "Desc",
        priority: "MEDIUM",
      },
    ],
  });

  const savedReqs = dupDraft.requirements.map((r, i) => ({
    ...r,
    status: "saved",
    savedId: `id-${i}`,
    savedIdentifier: i === 0 ? "REQ-001" : "REQ-001-1",
  }));
  const res = resolveTargetRequirementForTask(dupDraft.tasks[0], savedReqs, []);
  assert.equal(res.kind, "blocked");
  if (res.kind === "blocked") {
    assert.match(res.reason, /Ambiguous requirement reference 'REQ-001'/);
  }
});

test("Bug 2: backlog import handles total failure, lost-response timeout retry via Idempotency-Key, and accurate counts", async () => {
  const draft = initializeBacklogImportDraft(
    {
      project_key: "IDEM",
      requirements: [{ identifier: "REQ-010", title: "Durable Spec", description: "Safe retry" }],
      tasks: [
        {
          task_key: "IDEM-101",
          requirement_identifier: "REQ-010",
          title: "Durable Task",
          description: "Safe retry task",
          priority: "HIGH",
        },
      ],
    },
    (p, i) => `idem-${p}-${i}`
  );

  // Total failure keeps modal open and shows error counts (never clears preview or fakes success)
  const totalFail = await executeBacklogImport({
    projectId: "proj-idem",
    projectKey: "IDEM",
    draft,
    existingBoardRequirements: [],
    existingBoardTasks: [],
    createRequirement: async () => {
      throw new Error("503 Service Unavailable");
    },
    createTask: async () => {
      throw new Error("Should not be called while req failed");
    },
  });
  assert.equal(totalFail.bannerTone, "error");
  assert.equal(totalFail.shouldCloseModal, false);
  assert.equal(totalFail.anySaved, false);
  assert.equal(totalFail.counts.requirementsFailed, 1);
  assert.equal(totalFail.counts.tasksSkipped, 1);

  // Lost response after server save on Req -> retry with same Idempotency-Key replays existing ID without creating duplicate
  const serverReqStore = new Map();
  let reqCreateExecutions = 0;
  let simulateLostResponse = true;

  const lostResponseAttempt = await executeBacklogImport({
    projectId: "proj-idem",
    projectKey: "IDEM",
    draft: totalFail.draft,
    existingBoardRequirements: [],
    existingBoardTasks: [],
    createRequirement: async (_pid, body, idemKey) => {
      if (serverReqStore.has(idemKey)) {
        return serverReqStore.get(idemKey);
      }
      reqCreateExecutions += 1;
      const saved = { id: "server-req-10", ...body };
      serverReqStore.set(idemKey, saved);
      if (simulateLostResponse) {
        simulateLostResponse = false;
        throw new Error("Network timeout after server commit");
      }
      return saved;
    },
    createTask: async (_pid, body) => ({ id: "server-task-101", ...body }),
  });

  assert.equal(lostResponseAttempt.shouldCloseModal, false);
  assert.equal(reqCreateExecutions, 1);

  const recoveryRetry = await executeBacklogImport({
    projectId: "proj-idem",
    projectKey: "IDEM",
    draft: lostResponseAttempt.draft,
    existingBoardRequirements: [{ id: "server-req-10", identifier: "REQ-010", title: "Durable Spec" }],
    existingBoardTasks: [],
    createRequirement: async (_pid, body, idemKey) => {
      if (serverReqStore.has(idemKey)) {
        return serverReqStore.get(idemKey);
      }
      reqCreateExecutions += 1;
      const saved = { id: "duplicate-bug-req", ...body };
      serverReqStore.set(idemKey, saved);
      return saved;
    },
    createTask: async (_pid, body) => ({ id: "server-task-101", ...body }),
  });

  assert.equal(reqCreateExecutions, 1);
  assert.equal(recoveryRetry.allConfirmedSaved, true);
  assert.equal(recoveryRetry.shouldCloseModal, true);
  assert.equal(recoveryRetry.draft.requirements[0].savedId, "server-req-10");
  assert.equal(recoveryRetry.draft.tasks[0].resolvedRequirementId, "server-req-10");
});

// ---------------------------------------------------------------------------
// Bug 3: Standalone requirement persistence, stale-response guard, and independent section errors
// ---------------------------------------------------------------------------

test("Bug 3: explicit Standalone ('') requirement selection persists across board refreshes and stale section responses are ignored", async () => {
  const twoReqs = [
    { id: "req-1", projectId: "proj-a", identifier: "REQ-001", title: "First Requirement", status: "DRAFT" },
    { id: "req-2", projectId: "proj-a", identifier: "REQ-002", title: "Second Requirement", status: "DRAFT" },
  ];

  // Explicit Standalone selection ("") must NOT be overwritten when board requirements refresh
  assert.equal(resolveBoardRequirementSelectionAfterRefresh("", twoReqs, true), "");
  // Switching to a project without explicit prior choice resolves cleanly
  assert.equal(resolveBoardRequirementSelectionAfterRefresh("old-proj-req-99", twoReqs, false), "req-1");
  // Existing valid selection stays intact across refreshes
  assert.equal(resolveBoardRequirementSelectionAfterRefresh("req-2", twoReqs, true), "req-2");

  // Tasks fail while requirements succeed with 2 reqs & 0 tasks -> requirements remain "ready", tasks enter "error"
  let activeProj = "proj-a";
  let reqSeq = 1;
  const reqOutcome = await executeWorkspaceScopedSectionLoad({
    workspaceId: "ws-1",
    projectId: "proj-a",
    requestSeq: 1,
    fetcher: async () => twoReqs,
    isCurrentRequest: (_ws, pId, seq) => pId === activeProj && seq === reqSeq,
  });
  const tasksFailOutcome = await executeWorkspaceScopedSectionLoad({
    workspaceId: "ws-1",
    projectId: "proj-a",
    requestSeq: 1,
    fetcher: async () => {
      throw new Error("Tasks endpoint 503");
    },
    isCurrentRequest: () => true,
  });

  assert.equal(reqOutcome.ignored, false);
  if (!reqOutcome.ignored) {
    assert.equal(reqOutcome.state.status, "ready");
    assert.equal(filterProjectRequirements(reqOutcome.state.items, "proj-a", []).length, 2);
  }
  assert.equal(tasksFailOutcome.ignored, false);
  if (!tasksFailOutcome.ignored) {
    assert.equal(tasksFailOutcome.state.status, "error");
    assert.match(tasksFailOutcome.state.errorMessage || "", /Tasks endpoint 503/);
  }

  // Late response from proj-a after switching to proj-b is discarded cleanly
  let releaseOldFetch;
  const staleTaskLoad = executeWorkspaceScopedSectionLoad({
    workspaceId: "ws-1",
    projectId: "proj-a",
    requestSeq: 1,
    fetcher: () => new Promise((r) => { releaseOldFetch = () => r([{ id: "stale-t1", taskKey: "OLD-1" }]); }),
    isCurrentRequest: (_ws, pId) => pId === activeProj,
  });
  activeProj = "proj-b";
  releaseOldFetch();
  const staleResult = await staleTaskLoad;
  assert.equal(staleResult.ignored, true);
  assert.equal(createInitialSectionState("ws-1", "proj-b").status, "idle");

  // Verify /projects page source no longer has Object.values(reqIdMap)[0] fallback or [taskReqId] fetch dependency
  const projectsPage = fs.readFileSync(
    path.resolve(process.cwd(), "src/app/(dashboard)/projects/page.tsx"),
    "utf8"
  );
  assert.doesNotMatch(projectsPage, /Object\.values\(reqIdMap\)\[0\]/);
  assert.doesNotMatch(projectsPage, /fetchProjectDetails\s*=\s*useCallback[\s\S]*?\[taskReqId\]/);
  assert.match(projectsPage, /Retry Tasks/);
  assert.match(projectsPage, /Retry Requirements/);
  assert.match(projectsPage, /executeBacklogImport/);
});
