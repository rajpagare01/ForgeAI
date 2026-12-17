import test from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";
import {
  buildAuditExplorerQueryString,
  formatMttrDuration,
  getDoraBandColorClass,
  groupSearchHitsByType,
} from "../lib/enterprise-helpers.ts";
import { stripRefreshToken } from "../lib/bff-auth.ts";

function resolveSourceFile(rel) {
  if (fs.existsSync(path.resolve(rel))) return path.resolve(rel);
  if (fs.existsSync(path.resolve("frontend", rel))) return path.resolve("frontend", rel);
  return path.resolve(rel);
}

test("DORA Helpers: Band badge styling and MTTR formatting map cleanly", () => {
  assert.match(getDoraBandColorClass("ELITE"), /emerald/);
  assert.match(getDoraBandColorClass("HIGH"), /sky/);
  assert.match(getDoraBandColorClass("MEDIUM"), /amber/);
  assert.match(getDoraBandColorClass("LOW"), /rose/);

  assert.equal(formatMttrDuration(30), "30.0m");
  assert.equal(formatMttrDuration(150), "2.5h");
  assert.equal(formatMttrDuration(2880), "2.0d");
});

test("Global Search Helpers: Group federated search hits by entity type", () => {
  const grouped = groupSearchHitsByType([
    { type: "project", id: "1", title: "Alpha", subtitle: "P", href: "/projects/1", score: 1.0 },
    { type: "task", id: "2", title: "Fix auth", subtitle: "T", href: "/projects/1", score: 0.9 },
    { type: "task", id: "3", title: "Add MFA", subtitle: "T", href: "/projects/1", score: 0.8 },
  ]);

  assert.equal(grouped.project.length, 1);
  assert.equal(grouped.task.length, 2);
});

test("Audit Explorer Helpers: Query builder serializes filters and format safely", () => {
  const qs = buildAuditExplorerQueryString({
    service: "identity-service",
    eventType: "MFA_ENABLED",
    q: "admin",
    page: 1,
    size: 25,
    format: "csv",
  });
  const params = new URLSearchParams(qs);
  assert.equal(params.get("service"), "identity-service");
  assert.equal(params.get("eventType"), "MFA_ENABLED");
  assert.equal(params.get("q"), "admin");
  assert.equal(params.get("format"), "csv");
});

test("HttpOnly BFF Helpers: Strip refreshToken from JSON responses sent to browser memory", () => {
  const stripped = stripRefreshToken({
    accessToken: "jwt-123",
    refreshToken: "secret-refresh-token",
    user: { id: "u1", email: "user@acme.dev" },
  });
  assert.equal(stripped.accessToken, "jwt-123");
  assert.equal("refreshToken" in stripped, false);
});

test("Enterprise Expansion UI Modules & Routes exist on disk cleanly", () => {
  const expectedFiles = [
    "src/app/api/auth/login/route.ts",
    "src/app/api/auth/refresh/route.ts",
    "src/app/api/auth/logout/route.ts",
    "src/app/api/auth/session/route.ts",
    "src/app/(auth)/forgot-password/page.tsx",
    "src/app/(auth)/reset-password/page.tsx",
    "src/app/(dashboard)/settings/security/page.tsx",
    "src/components/search/CommandPalette.tsx",
    "src/components/notifications/NotificationCenter.tsx",
    "src/components/security/SecuritySettingsPanel.tsx",
    "src/components/projects/DoraMetricsDashboard.tsx",
    "src/components/projects/ReleaseTimeline.tsx",
    "src/components/operations/AuditExplorerPanel.tsx",
  ];
  for (const rel of expectedFiles) {
    assert.ok(fs.existsSync(resolveSourceFile(rel)), `Missing required module ${rel}`);
  }
});

test("SecuritySettingsPanel renders QR canvas and never exposes raw otpauthUri in JSX", () => {
  const src = fs.readFileSync(
    resolveSourceFile("src/components/security/SecuritySettingsPanel.tsx"),
    "utf8"
  );
  assert.match(src, /QRCode\.toCanvas/);
  assert.equal(src.includes("{mfaSetup.otpauthUri}"), false);
});
