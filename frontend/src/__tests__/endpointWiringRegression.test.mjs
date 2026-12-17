import test from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";

function resolveFrontendFile(rel) {
  if (fs.existsSync(path.resolve(rel))) return path.resolve(rel);
  if (fs.existsSync(path.resolve("frontend", rel))) return path.resolve("frontend", rel);
  return path.resolve(rel);
}

test("All Part 2 UI pages & modular components exist on disk", () => {
  const requiredFiles = [
    "src/app/(dashboard)/settings/organization/page.tsx",
    "src/app/invitations/accept/page.tsx",
    "src/app/(dashboard)/settings/profile/page.tsx",
    "src/components/repositories/InstallationSyncDrawer.tsx",
    "src/components/repositories/RepoFilePreviewDrawer.tsx",
    "src/components/testing/RetentionPolicyModal.tsx",
    "src/components/testing/BatchResultsUploadModal.tsx",
    "src/components/traceability/RequirementTestsPanel.tsx",
    "src/components/ai/AiIndexingAndSyncPanel.tsx",
    "src/components/ai/AnalysisDrilldownPanel.tsx",
    "src/components/ai/CrossRepoDependencyPanel.tsx",
  ];

  for (const file of requiredFiles) {
    assert.ok(fs.existsSync(resolveFrontendFile(file)), `Expected UI module missing: ${file}`);
  }
});

test("Sidebar and TopNav expose Team & Org and Profile links", () => {
  const sidebarSrc = fs.readFileSync(resolveFrontendFile("src/components/navigation/Sidebar.tsx"), "utf8");
  const topNavSrc = fs.readFileSync(resolveFrontendFile("src/components/navigation/TopNav.tsx"), "utf8");

  assert.match(sidebarSrc, /href:\s*"\/settings\/organization"/);
  assert.match(sidebarSrc, /Team & Org/);
  assert.match(topNavSrc, /href="\/settings\/profile"/);
  assert.match(topNavSrc, /href="\/settings\/organization"/);
});

test("api-client.ts exposes typed bindings for every Part 2 backend endpoint", () => {
  const apiSrc = fs.readFileSync(resolveFrontendFile("src/lib/api-client.ts"), "utf8");

  const expectedSnippets = [
    "/api/v1/organizations/${organizationId}/members",
    "/api/v1/organizations/${organizationId}/membership/me",
    "/api/v1/organizations/${organizationId}/members/${targetUserId}/role",
    "/api/v1/organizations/${organizationId}/transfer-ownership",
    "/api/v1/organizations/${organizationId}/leave",
    "/api/v1/organizations/${organizationId}/invitations",
    "/api/v1/invitations/accept",
    "/api/v1/organizations/${organizationId}/teams/${teamId}",
    "/api/v1/organizations/${organizationId}/teams/${teamId}/members/${memberId}/role",
    "/api/v1/organizations/${organizationId}/roles/${roleId}/permissions",
    "/api/v1/workspaces/me/personal",
    "/api/v1/workspaces/organization/${organizationId}",
    "/api/v1/users/me/username",
    "/api/v1/users/me/email/request",
    "/api/v1/users/me/email/verify",
    "/api/v1/users/me/password",
    "/api/v1/auth/logout-all",
    "/api/v1/users/me/deactivate",
    "/api/v1/auth/github/config",
    "/api/v1/installations/current",
    "/api/v1/installations/discover",
    "/api/v1/installations/claim",
    "/api/v1/installations/auto-onboard",
    "/api/v1/installations/${installationId}/reconcile",
    "/api/v1/repositories/${repositoryId}/sync/commits",
    "/api/v1/repositories/${repositoryId}/sync/pull-requests",
    "/api/v1/repositories/${repositoryId}/contents/",
    "/api/v1/testing/retention-policy",
    "/api/v1/test-runs/${runId}/results/batch",
    "/api/v1/traceability/requirements/",
    "/api/v1/ai/index/enqueue",
    "/api/v1/ai/sync/push",
    "/api/v1/ai/jobs/",
    "/analyses/${encodeURIComponent(analysisId)}/security",
    "/analyses/${encodeURIComponent(analysisId)}/reliability",
    "/analyses/${encodeURIComponent(analysisId)}/actions",
    "/api/v1/ai/test-impact/",
    "/api/v1/ai/merge-readiness/",
    "/actions/${encodeURIComponent(actionId)}/patch",
    "/actions/${encodeURIComponent(actionId)}/effectiveness",
    "/repositories/${encodeURIComponent(repositoryId)}/dependencies",
    "/repositories/${encodeURIComponent(repositoryId)}/distributed-impact",
  ];

  for (const snippet of expectedSnippets) {
    assert.ok(apiSrc.includes(snippet), `api-client.ts missing expected endpoint contract: ${snippet}`);
  }
});

test("Login & Register pages dynamically gate GitHub OAuth on /api/v1/auth/github/config", () => {
  const loginSrc = fs.readFileSync(resolveFrontendFile("src/app/(auth)/login/page.tsx"), "utf8");
  const registerSrc = fs.readFileSync(resolveFrontendFile("src/app/(auth)/register/page.tsx"), "utf8");

  assert.match(loginSrc, /getGitHubAuthConfig/);
  assert.match(loginSrc, /resolveSafeRedirect/);
  assert.match(registerSrc, /getGitHubAuthConfig/);
});
