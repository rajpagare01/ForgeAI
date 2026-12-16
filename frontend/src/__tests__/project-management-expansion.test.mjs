import test from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";

import {
  applyTaskPatchOptimistic,
  buildReorderPayload,
  buildTaskSearchQuery,
  computeSprintRolloverState,
  filterAndSortBoardTasks,
} from "../lib/project-board-helpers.ts";

test("buildTaskSearchQuery serializes multi-filter search and pagination parameters", () => {
  const qs = buildTaskSearchQuery({
    q: "oauth",
    status: "IN_PROGRESS",
    priority: "HIGH",
    taskType: "BUG",
    assigneeId: "user-1",
    labelId: "lbl-9",
    sprintId: "sp-2",
    overdue: true,
    sortBy: "dueDate",
    sortDir: "asc",
    page: 1,
    size: 25,
  });

  const params = new URLSearchParams(qs);
  assert.equal(params.get("q"), "oauth");
  assert.equal(params.get("status"), "IN_PROGRESS");
  assert.equal(params.get("priority"), "HIGH");
  assert.equal(params.get("taskType"), "BUG");
  assert.equal(params.get("assigneeId"), "user-1");
  assert.equal(params.get("labelId"), "lbl-9");
  assert.equal(params.get("sprintId"), "sp-2");
  assert.equal(params.get("overdue"), "true");
  assert.equal(params.get("sortBy"), "dueDate");
  assert.equal(params.get("sortDir"), "asc");
  assert.equal(params.get("page"), "1");
  assert.equal(params.get("size"), "25");

  const backlogQs = buildTaskSearchQuery({ backlogOnly: true, sprintId: "ignored" });
  const backlogParams = new URLSearchParams(backlogQs);
  assert.equal(backlogParams.get("backlogOnly"), "true");
  assert.equal(backlogParams.get("sprintId"), null);
});

test("filterAndSortBoardTasks handles text, label, overdue filters, and LexoRank ordering", () => {
  const now = Date.parse("2026-12-16T12:00:00Z");
  const tasks = [
    {
      id: "t1",
      projectId: "p1",
      taskKey: "PRJ-1",
      title: "Fix OAuth token leak",
      description: "Token refresh check",
      status: "IN_PROGRESS",
      priority: "HIGH",
      taskType: "BUG",
      boardRank: "u",
      dueDate: "2026-12-15T00:00:00Z",
      labels: [{ id: "l-sec", projectId: "p1", name: "Security", color: "#ef4444" }],
      updatedAt: "2026-12-16T00:00:00Z",
    },
    {
      id: "t2",
      projectId: "p1",
      taskKey: "PRJ-2",
      title: "Earlier ranked OAuth bug",
      description: "Scope check",
      status: "IN_PROGRESS",
      priority: "HIGH",
      taskType: "BUG",
      boardRank: "a",
      dueDate: "2026-12-10T00:00:00Z",
      labels: [{ id: "l-sec", projectId: "p1", name: "Security", color: "#ef4444" }],
      updatedAt: "2026-12-16T00:00:00Z",
    },
    {
      id: "t3",
      projectId: "p1",
      taskKey: "PRJ-3",
      title: "Done bug",
      description: "Resolved",
      status: "DONE",
      priority: "HIGH",
      taskType: "BUG",
      boardRank: "m",
      dueDate: "2026-12-01T00:00:00Z",
      labels: [{ id: "l-sec", projectId: "p1", name: "Security", color: "#ef4444" }],
      updatedAt: "2026-12-16T00:00:00Z",
    },
  ];

  const overdueBugs = filterAndSortBoardTasks(
    tasks,
    { q: "oauth", taskType: "BUG", labelId: "l-sec", overdue: true },
    now
  );
  assert.deepEqual(
    overdueBugs.map((t) => t.id),
    ["t2", "t1"]
  );
});

test("computeSprintRolloverState rolls unfinished tasks into next sprint or backlog while preserving DONE items", () => {
  const tasks = [
    {
      id: "1",
      projectId: "p1",
      taskKey: "T-1",
      title: "Done item",
      description: "",
      status: "DONE",
      priority: "MEDIUM",
      sprintId: "s1",
      updatedAt: "",
    },
    {
      id: "2",
      projectId: "p1",
      taskKey: "T-2",
      title: "In progress item",
      description: "",
      status: "IN_PROGRESS",
      priority: "HIGH",
      sprintId: "s1",
      updatedAt: "",
    },
    {
      id: "3",
      projectId: "p1",
      taskKey: "T-3",
      title: "Todo item",
      description: "",
      status: "TODO",
      priority: "LOW",
      sprintId: "s1",
      updatedAt: "",
    },
  ];

  const rolledNext = computeSprintRolloverState(tasks, "s1", "s2");
  assert.equal(rolledNext.rolledOverCount, 2);
  assert.equal(rolledNext.updatedTasks.find((t) => t.id === "1")?.sprintId, "s1");
  assert.equal(rolledNext.updatedTasks.find((t) => t.id === "2")?.sprintId, "s2");
  assert.equal(rolledNext.updatedTasks.find((t) => t.id === "3")?.sprintId, "s2");

  const rolledBacklog = computeSprintRolloverState(tasks, "s1", null);
  assert.equal(rolledBacklog.rolledOverCount, 2);
  assert.equal(rolledBacklog.updatedTasks.find((t) => t.id === "2")?.sprintId, null);
});

test("applyTaskPatchOptimistic and buildReorderPayload maintain task drawer and Kanban order state", () => {
  const baseTasks = [
    { id: "a", projectId: "p", taskKey: "T-1", title: "A", description: "", status: "TODO", priority: "LOW", updatedAt: "" },
    { id: "b", projectId: "p", taskKey: "T-2", title: "B", description: "", status: "TODO", priority: "MEDIUM", updatedAt: "" },
    { id: "c", projectId: "p", taskKey: "T-3", title: "C", description: "", status: "TODO", priority: "HIGH", updatedAt: "" },
  ];

  const patched = applyTaskPatchOptimistic(baseTasks, "b", {
    title: "B Updated",
    storyPoints: 5,
    taskType: "STORY",
  });
  assert.equal(patched[1].title, "B Updated");
  assert.equal(patched[1].storyPoints, 5);
  assert.equal(patched[0].title, "A");

  // Moving 'c' between 'a' and 'b' (index 1 in siblings ['a', 'b'])
  const payload = buildReorderPayload(baseTasks, "c", "IN_PROGRESS", 1);
  assert.deepEqual(payload, {
    status: "IN_PROGRESS",
    previousTaskId: "a",
    nextTaskId: "b",
  });
});

test("Phase 5 modular components exist under components/projects/ with SSE and CRUD integration", () => {
  const root = path.resolve(process.cwd(), "src");
  const requiredComponents = [
    "components/projects/TaskDetailDrawer.tsx",
    "components/projects/SprintManagerPanel.tsx",
    "components/projects/ProjectFiltersBar.tsx",
    "components/projects/WorkflowColumnsModal.tsx",
    "components/projects/EntityEditModals.tsx",
  ];
  for (const rel of requiredComponents) {
    assert.equal(fs.existsSync(path.join(root, rel)), true, `Missing component ${rel}`);
  }
  const boardPage = fs.readFileSync(
    path.join(root, "app/(dashboard)/projects/[projectId]/page.tsx"),
    "utf8"
  );
  assert.match(boardPage, /TaskDetailDrawer/);
  assert.match(boardPage, /SprintManagerPanel/);
  assert.match(boardPage, /ProjectFiltersBar/);
  assert.match(boardPage, /events\/stream/);
  assert.match(boardPage, /split\(\/\\r\?\\n\\r\?\\n\/\)/);
  assert.match(boardPage, /401.*403.*404/);
  assert.match(boardPage, /Math\.min\(30000,\s*backoffMs \* 2\)/);
});
