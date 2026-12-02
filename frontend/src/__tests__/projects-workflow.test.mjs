import test from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";

const {
  createInitialMembersState,
  executeWorkspaceScopedMembersLoad,
  executeProjectCreateWithOptionalLink,
  executeProjectLinkRetry,
  filterProjectRequirements,
  formatMemberOptionLabel,
  resolveTaskAssigneeLabel,
} = await import("../lib/project-board-helpers.ts");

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

  // MemberPicker handles empty vs error + Retry explicitly
  assert.match(memberPicker, /No eligible teammates/);
  assert.match(memberPicker, /Could not load teammates/);
  assert.match(memberPicker, /Retry/);
});
