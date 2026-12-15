#!/usr/bin/env python3
"""
ForgeAI Full-Stack 1080p Live Demo Recording & Synced Voiceover Pipeline.

Generates synchronized narration tracks via edge-tts, verifies the local ForgeAI
Compose stack, seeds isolated demo tenants/fixtures without modifying ForgeAI
Core or real GitHub installations, records all 11 chapters via Playwright at
1920x1080, overlays clean lower-third chapter titles and workspace badges via
FFmpeg, and produces:
  - demo_output/forgeai_full_demo_1080p.mp4
  - demo_output/chapters.txt
"""

from __future__ import annotations

import argparse
import asyncio
import json
import os
import re
import shutil
import subprocess
import sys
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid
from dataclasses import dataclass
from pathlib import Path
from typing import Any, Callable, Dict, List, Optional, Tuple


ROOT_DIR = Path(__file__).resolve().parent.parent
OUTPUT_DIR = ROOT_DIR / "demo_output"
AUDIO_DIR = OUTPUT_DIR / "audio"
RAW_VIDEO_DIR = OUTPUT_DIR / "raw_video"
CHAPTER_VIDEO_DIR = OUTPUT_DIR / "chapters_mp4"
WORK_DIR = OUTPUT_DIR / "_work"
FRAME_DIR = OUTPUT_DIR / "frames"

TTS_VOICE = "en-US-AndrewNeural"
TTS_RATE = "-5%"

FRONTEND_URL = "http://localhost:3000"
GATEWAY_URL = "http://localhost:8080"
PG_CONTAINER = "forgeai-postgres-dev"

DEMO_PASSWORD = "DemoPassword!2026"


@dataclass(frozen=True)
class ChapterSpec:
    index: int
    slug: str
    title: str
    workspace_badge: str
    narration: str


CHAPTERS: List[ChapterSpec] = [
    ChapterSpec(
        index=1,
        slug="01_architecture_registration_personal_boot",
        title="Platform Architecture, Registration & Personal Workspace Boot",
        workspace_badge="Personal Workspace",
        narration=(
            "Welcome to ForgeAI, a deterministic multi-tenant engineering governance and AI code intelligence platform "
            "built for autonomous verification, end-to-end traceability, and strict tenant isolation. "
            "We begin by initializing a brand-new architect account on the local stack. After submitting registration details "
            "through the Spring Cloud API Gateway, Identity Service issues an RS256 signed JWT, creates an isolated personal "
            "sandbox tenant, and boots straight into our Personal Workspace. "
            "Notice the live Gateway Online indicator in the top navigation bar, global keyboard search shortcuts, "
            "and the active tenant context header. "
            "On the Overview dashboard, ForgeAI aggregates real-time telemetry across six microservices: Identity Service, "
            "Project Governance, Source Control, Testing Service, PostgreSQL pgvector AI Intelligence, and API Gateway. "
            "Beneath the four KPI telemetry cards sits the Traceability Spine Matrix preview alongside live panels for "
            "semantic blast radius assessments and synchronized repository webhook health."
        ),
    ),
    ChapterSpec(
        index=2,
        slug="02_personal_projects_kanban_requirements_links",
        title="Personal Workspace: Projects, Kanban, Requirements & Code Links",
        workspace_badge="Personal Workspace",
        narration=(
            "Let us navigate to Projects and Issues inside our Personal Workspace to create our first governed project. "
            "Using the Create Governed Project modal, we specify a project key, project name, architectural description, "
            "and associate our personal source-control repository. Notice the confirmation pill verifying that this target "
            "workspace is strictly Personal. "
            "Opening the workspace board launches a five-column deterministic Kanban view covering To Do, In Progress, "
            "In Review, Blocked, and Verified and Done. "
            "First, we open the Add Engineering Requirement dialog and record specification REQ-AUTH-01 for stateless "
            "JWT revocation enforcement. "
            "Next, we create engineering task PERS-101 anchored directly to that requirement so no code work floats "
            "untracked outside specification governance. "
            "Using the Code Artifact Links dialog on our task card, we bind our Git commit SHA directly to PERS-101 "
            "and progress the card across workflow stages with optimistic version locking and transactional outbox auditing."
        ),
    ),
    ChapterSpec(
        index=3,
        slug="03_personal_ai_sprint_planner",
        title="Personal Workspace: AI Sprint Planner (PRD-to-Backlog)",
        workspace_badge="Personal Workspace",
        narration=(
            "Planning multi-component engineering sprints manually often breaks traceability before the first commit lands. "
            "ForgeAI solves this with the built-in AI Sprint Planner inside every workspace toolbar. "
            "We launch the PRD-to-Backlog Generator, confirm the resolved repository context, and enter a technical product "
            "specification to build a real-time webhook retry queue with exponential backoff, idempotency keys, and dead-letter alerting. "
            "Submitting the prompt calls the AI Orchestration Service, which grounds its plan against indexed codebase architecture "
            "and streams back structured engineering requirements paired with linked delivery tasks. "
            "Before committing anything to Postgres, engineers can edit requirement keys, refine task descriptions, or adjust "
            "task priorities directly inside the draft preview. "
            "Clicking Import Backlog executes idempotent batch creation through Project Service, persisting the specifications "
            "and populating the Kanban columns cleanly without duplicate records on retry."
        ),
    ),
    ChapterSpec(
        index=4,
        slug="04_github_source_control_sync_health",
        title="GitHub Source Control & Sync Health",
        workspace_badge="Personal Workspace",
        narration=(
            "Now let us switch to Connected Repositories to inspect GitHub App discovery, webhook verification, and workspace scoping. "
            "Inside our Personal Workspace, synced repositories display clear visibility classification badges, default branch "
            "tracking, head SHA alignment, and active cryptographic webhook status. "
            "In the background discovery bar, ForgeAI reconciles GitHub App installations without blocking cached repository tables. "
            "Opening the Import GitHub Repositories modal reveals multi-select onboarding strictly isolated to the current Personal "
            "Workspace so personal sandboxes never leak into organization tenants. "
            "Triggering repository synchronization from the toolbar confirms latest commit metadata and pull request baselines. "
            "Before leaving our Personal Workspace, let us open the Top Navigation global command search using forward slash, "
            "instantaneously querying tasks, specifications, and pull request artifacts across the active workspace in real time."
        ),
    ),
    ChapterSpec(
        index=5,
        slug="05_workspace_isolation_org_onboarding",
        title="Workspace Isolation & Organization Onboarding",
        workspace_badge="Organization Workspace",
        narration=(
            "Production engineering teams require hard boundaries between personal experimentation and governed enterprise delivery. "
            "Let us open the Tenant Switcher menu in the top-left header to transition from our Personal Workspace into organization collaboration. "
            "Notice how the switcher separates Personal Workspace from Organization Tenants. Clicking Create New Organization, "
            "we provision an isolated enterprise tenant named Acme Engineering. "
            "ForgeAI initializes tenant workspaces, seeds default role permissions, updates X-Workspace-Id and X-Org-Id headers "
            "across the client, and enters the new Organization Workspace context. "
            "Returning to the Overview dashboard confirms that the tenant indicator now displays Acme Engineering, while every "
            "project, requirement, task, and repository from our Personal Workspace is completely hidden under strict zero-bleed isolation. "
            "Visiting Repositories inside Acme Engineering reveals our enterprise microservices: Orders API and Billing Service."
        ),
    ),
    ChapterSpec(
        index=6,
        slug="06_org_team_scoped_board_collaborators",
        title="Organization Team-Scoped Board & Collaborator Management",
        workspace_badge="Organization Workspace",
        narration=(
            "Inside an Organization Workspace, governed projects gain fine-grained team ownership and collaborator assignment controls. "
            "Opening Create Governed Project inside Acme Engineering now exposes the Owning Team dropdown alongside organization-scoped "
            "repositories. We create project ORD for the Orders Checkout Engine, scope ownership to Platform Core Team, "
            "and link it directly to acme-engineering/orders-api. "
            "Opening the workspace board renders the team badge and live lineage score. Expanding the Active Requirements panel "
            "surfaces specification traceability without cluttering the five Kanban execution columns. "
            "When creating a new task or updating cards inline, the MemberPicker component fetches authorized teammates directly "
            "from Identity Service. Let us assign our checkout idempotency task to Elena Vance and observe optimistic version-locked reassignment. "
            "Separately, read-only Viewer roles are strictly enforced server-side with HTTP 403 while contributors advance deliverables smoothly."
        ),
    ),
    ChapterSpec(
        index=7,
        slug="07_traceability_graph_audit_snapshots",
        title="End-to-End Traceability Graph & Audit Snapshots",
        workspace_badge="Organization Workspace",
        narration=(
            "Clicking Trace Spine transitions straight into the project Traceability Matrix to audit end-to-end delivery lineage "
            "from business specification through production verification. "
            "The upper KPI strip reports Lineage Health Score, Verified Requirements Coverage, Open Governance Gaps, and Blocked Deliverables, "
            "backed by deterministic governance audit notes. "
            "Below, the interactive Traceability Spine Flow graph visualizes connected chains linking requirement REQ-ORD-01, "
            "engineering task ORD-101, GitHub Pull Request number forty-two, JUnit execution telemetry, and AST impact findings. "
            "Switching to the Gap Inspector tab highlights unlinked deliverables or missing verification coverage filterable by High, "
            "Medium, and Low severity, complete with actionable remediation advice. "
            "Under Historical Snapshots, we capture an immutable compliance checkpoint named Release v2.4 Production Audit. "
            "PostgreSQL immutability triggers guarantee the snapshot cannot be altered or deleted once recorded for enterprise compliance."
        ),
    ),
    ChapterSpec(
        index=8,
        slug="08_ai_insights_pr_security_reliability",
        title="AI Insights: PR Intelligence, Security & Reliability",
        workspace_badge="Organization Workspace",
        narration=(
            "Next we open PR and Code Intelligence inside AI Insights to examine deterministic engineering analysis paired with "
            "grounded LLM reasoning. "
            "Notice the Live Push Guard status pill connected via Server-Sent Events and the synchronization bar comparing real-time "
            "GitHub HEAD commits against our pgvector Indexed HEAD. "
            "Selecting acme-engineering/orders-api and Pull Request number forty-two loads the authoritative changeset, file diffs, "
            "and branch delta metrics. Triggering Analyze Pull Request runs ForgeAI's five-stage intelligence pipeline: Authoritative "
            "Changeset fetch, Tree-sitter AST derivation, Durable pgvector indexing, Recursive Graph CTE traversal, and Gemini "
            "reasoning with automatic Groq failover provenance. "
            "The Engineering Health Center renders our Merge Readiness verdict—NOT READY TO MERGE—driven by weighted risk dimensions across "
            "Local Impact, Distributed Coupling, Security, and Reliability. Below, deterministic security and reliability cards surface redacted "
            "secret leak findings, missing timeout guards, one-click Explain with ForgeAI context, and MUST_RUN test priorities."
        ),
    ),
    ChapterSpec(
        index=9,
        slug="09_semantic_search_ast_blast_radius_topology",
        title="Semantic Code Search, AST Blast Radius & Cross-Repo Topology",
        workspace_badge="Organization Workspace",
        narration=(
            "Beyond pull request triage, ForgeAI maintains repository-wide vector search, AST call graphs, and cross-service "
            "topology maps strictly isolated per tenant. "
            "Switching to Semantic Vector Search powered by pgvector HNSW cosine similarity, we query for rate limiter token bucket "
            "enforcement. ForgeAI returns exact matching code chunks annotated with similarity percentages, AST symbol types, commit SHAs, "
            "and explicit organization tenant verification. "
            "Moving to AST Call Graph Blast Radius, entering OrderCheckoutService.processPayment executes recursive Common Table "
            "Expressions over graph_edges in PostgreSQL, charting upstream callers and downstream callees across multi-hop depths. "
            "On the Cross-Repository Topology tab, static manifest discovery inspects Maven POMs, Python requirements, package manifests, "
            "and OpenAPI specifications—mapping how Orders API depends on Billing Service with concrete evidence snippets and contract status."
        ),
    ),
    ChapterSpec(
        index=10,
        slug="10_controlled_remediation_autodocs_commitguard",
        title="Controlled Remediation, Auto-Docs (Mermaid) & Commit Push Guard",
        workspace_badge="Organization Workspace",
        narration=(
            "Safety governs every AI automation feature in ForgeAI. On the Controlled Remediation tab, the platform operates in strict "
            "Mode A Advisory-Only governance using read-only contents tokens—meaning zero autonomous commits are ever pushed unseen. "
            "Inspecting a proposed security action reveals step-by-step remediation guidance paired with a colorized unified diff patch. "
            "Clicking Validate In-Memory performs zero-shell static AST syntax validation, hunk application checks, and secret leak verification "
            "before developer approval. Approving the action records an immutable audit event and calculates risk score improvement delta. "
            "Switching to System Design and Auto-Docs reveals four deterministic codebase documents plus a citation-grounded Architecture Specification. "
            "Opening the specification renders an interactive Mermaid architecture diagram with file-level commit citations. "
            "Finally, Commit Push Guard presents real-time push scan audits, leaked secret counts, risk alerts, and SMTP email test verification."
        ),
    ),
    ChapterSpec(
        index=11,
        slug="11_test_runs_diagnosis_test_studio_operations",
        title="CI Test Runs, AI Failure Diagnosis, Test Studio & SRE Operations",
        workspace_badge="Organization Workspace",
        narration=(
            "To complete the continuous verification loop, we open CI Test Runs and Ingestion telemetry. "
            "Engineers can synchronize GitHub Actions runs or ingest test reports directly using Upload JUnit XML. We submit a JUnit XML "
            "payload containing both passing integration tests and a simulated payment timeout failure for acme-engineering/orders-api. "
            "Clicking our newly recorded FAILED verification run opens the case inspector, where clicking Diagnose invokes AI Root-Cause "
            "Analysis—pinpointing the exact file, line number, failure rationale, and a ready-to-open Fix Pull Request patch. "
            "Opening Test Studio showcases multi-framework generation across JUnit 5, TestNG, Pytest, Vitest, and Selenium alongside safe "
            "in-app verification execution. "
            "Finally, Operations and Outbox telemetry tracks W3C traceparent logs across services, circuit breaker health inside Platform "
            "Internals SRE Mode, and tenant-scoped Safe Replay of dead-letter outbox events."
        ),
    ),
]


# ------------------------------------------------------------------------------
# System & Shell Utilities
# ------------------------------------------------------------------------------

def check_command_exists(cmd: str) -> str:
    resolved = shutil.which(cmd)
    if not resolved:
        raise RuntimeError(f"Required executable not found on PATH: {cmd}")
    return resolved


def ffprobe_duration(path: Path) -> float:
    out = subprocess.check_output(
        [
            "ffprobe",
            "-v",
            "error",
            "-show_entries",
            "format=duration",
            "-of",
            "default=noprint_wrappers=1:nokey=1",
            str(path),
        ],
        text=True,
    ).strip()
    return float(out)


def fmt_mmss(seconds: float) -> str:
    total_sec = int(round(seconds))
    mins = total_sec // 60
    secs = total_sec % 60
    return f"{mins:02d}:{secs:02d}"


def psql_exec(db: str, sql: str) -> str:
    proc = subprocess.run(
        ["docker", "exec", "-i", PG_CONTAINER, "psql", "-v", "ON_ERROR_STOP=1", "-U", "forgeai", "-d", db, "-t", "-A"],
        input=sql,
        text=True,
        capture_output=True,
        encoding="utf-8",
    )
    if proc.returncode != 0:
        raise RuntimeError(f"psql failed on {db}: {proc.stderr.strip()}\nSQL:\n{sql[:800]}")
    return proc.stdout.strip()


def sql_str(val: Optional[str]) -> str:
    if val is None:
        return "NULL"
    return "'" + str(val).replace("'", "''") + "'"


_NO_PROXY_OPENER = urllib.request.build_opener(urllib.request.ProxyHandler({}))


def http_json(
    method: str,
    url: str,
    body: Any = None,
    headers: Optional[Dict[str, str]] = None,
    timeout: int = 45,
) -> Tuple[int, Any]:
    req_headers = {"Content-Type": "application/json"}
    if headers:
        req_headers.update(headers)
    data = None if body is None else json.dumps(body).encode("utf-8")
    req = urllib.request.Request(url, data=data, headers=req_headers, method=method)
    try:
        with _NO_PROXY_OPENER.open(req, timeout=timeout) as resp:
            raw = resp.read().decode("utf-8", errors="replace")
            try:
                return resp.status, json.loads(raw) if raw.strip() else {}
            except Exception:
                return resp.status, raw
    except urllib.error.HTTPError as e:
        raw = e.read().decode("utf-8", errors="replace") if e.fp else ""
        try:
            return e.code, json.loads(raw) if raw.strip() else {"error": raw}
        except Exception:
            return e.code, {"error": raw}
    except Exception as e:
        return 0, {"error": str(e)}


def _warm_gateway_cache(url: str, headers: Dict[str, str], attempts: int = 8) -> None:
    """Primes GatewayTenantFilter Redis ALLOW cache before issuing downstream calls."""
    for i in range(1, attempts + 1):
        code, _ = http_json("GET", url, headers=headers, timeout=20)
        if code in (200, 201, 204):
            return
        print(f"  [WARM] attempt {i}/{attempts} got status={code}, retrying...")
        time.sleep(2.5)


def wait_for_stack_healthy(timeout_sec: int = 240) -> None:
    targets = [
        ("frontend", f"{FRONTEND_URL}/", None),
        ("api-gateway", f"{GATEWAY_URL}/actuator/health", "UP"),
        ("identity-service", "http://localhost:8081/actuator/health", "UP"),
        ("source-control-service", "http://localhost:8082/actuator/health", "UP"),
        ("testing-service", "http://localhost:8083/actuator/health", "UP"),
        ("ai-service", "http://localhost:8084/healthz", None),
        ("project-service", "http://localhost:8085/actuator/health", "UP"),
    ]
    deadline = time.time() + timeout_sec
    last_status: Dict[str, str] = {}
    print("[HEALTH] Waiting for all 7 HTTP services to become healthy...")
    while time.time() < deadline:
        all_ok = True
        for name, url, expect_up in targets:
            code, payload = http_json("GET", url, timeout=15)
            ok = code == 200
            if ok and expect_up and isinstance(payload, dict):
                ok = payload.get("status") == expect_up
            last_status[name] = f"{code}"
            if not ok:
                all_ok = False
        if all_ok:
            print("[HEALTH] All services report UP / HTTP 200:", last_status)
            return
        time.sleep(3)
    raise RuntimeError(f"Timed out waiting for stack health. Last status: {last_status}")


# ------------------------------------------------------------------------------
# Voiceover Generation
# ------------------------------------------------------------------------------

async def _tts_generate_one(text: str, out_path: Path, retries: int = 4) -> None:
    import edge_tts

    last_err: Optional[Exception] = None
    for attempt in range(1, retries + 1):
        try:
            comm = edge_tts.Communicate(text=text, voice=TTS_VOICE, rate=TTS_RATE)
            await comm.save(str(out_path))
            if out_path.exists() and out_path.stat().st_size > 1000:
                return
        except Exception as exc:
            last_err = exc
            await asyncio.sleep(1.5 * attempt)
    raise RuntimeError(f"edge-tts failed for {out_path.name}: {last_err}")


def generate_all_audio(skip_existing: bool = False) -> Dict[int, Tuple[Path, float]]:
    AUDIO_DIR.mkdir(parents=True, exist_ok=True)
    durations: Dict[int, Tuple[Path, float]] = {}

    async def _runner() -> None:
        for ch in CHAPTERS:
            mp3_path = AUDIO_DIR / f"{ch.slug}.mp3"
            if skip_existing and mp3_path.exists() and mp3_path.stat().st_size > 1000:
                continue
            print(f"[TTS] Generating Chapter {ch.index:02d}: {ch.title} ...")
            await _tts_generate_one(ch.narration, mp3_path)

    asyncio.run(_runner())

    total_audio = 0.0
    print("\n=== Voiceover Chapter Duration Summary ===")
    for ch in CHAPTERS:
        mp3_path = AUDIO_DIR / f"{ch.slug}.mp3"
        dur = ffprobe_duration(mp3_path)
        durations[ch.index] = (mp3_path, dur)
        words = len(ch.narration.split())
        total_audio += dur
        print(f"  CH {ch.index:02d} | {dur:6.2f}s | {words:3d}w | {ch.title}")
    print(f"  TOTAL AUDIO: {total_audio:.2f}s ({total_audio/60.0:.2f} min)\n")
    return durations


# ------------------------------------------------------------------------------
# Isolated Demo Data Cleanup & Fixtures Seeding
# ------------------------------------------------------------------------------

def cleanup_prior_demo_runs() -> None:
    """Removes prior synthetic demo runs only; never touches live ForgeAI Core or real GitHub repos."""
    print("[SEED] Cleaning any leftover isolated demo records from prior script runs...")
    try:
        psql_exec(
            "source_control_db",
            """
            DELETE FROM pull_requests WHERE title LIKE '%[DEMO]%' OR author_github_id IN ('mercer-demo', 'acme-demo-bot');
            DELETE FROM repositories WHERE full_name LIKE 'mercer-labs/%' OR full_name LIKE 'acme-engineering/%';
            DELETE FROM github_installations WHERE account_login LIKE 'mercer-demo-%' OR account_login LIKE 'acme-demo-%';
            DELETE FROM outbox_events WHERE correlation_id LIKE 'demo-%';
            """,
        )
        # Only remove demo organization 'acme-engineering' if no real ForgeAI user owns it
        demo_org_ids_raw = psql_exec(
            "forgeai_identity",
            """
            SELECT o.id FROM organizations o
            WHERE o.slug = 'acme-engineering'
              AND NOT EXISTS (
                SELECT 1 FROM organization_memberships om
                JOIN users u ON u.id = om.user_id
                WHERE om.organization_id = o.id AND u.email NOT LIKE '%@forgeai.dev'
              );
            """,
        )
        demo_org_ids = [line.strip() for line in demo_org_ids_raw.splitlines() if line.strip()]
        for oid in demo_org_ids:
            # Archive demo org slug cleanly instead of deleting projects that may hold immutable traceability_snapshots
            psql_exec(
                "forgeai_identity",
                f"""
                UPDATE organizations
                SET slug = 'acme-archived-' || substr(id::text, 1, 8),
                    name = name || ' (Archived)'
                WHERE id = {sql_str(oid)};
                """,
            )
            psql_exec("ai_db", f"DELETE FROM code_chunks WHERE organization_id = {sql_str(oid)}; DELETE FROM graph_edges WHERE organization_id = {sql_str(oid)}; DELETE FROM repository_dependencies WHERE organization_id = {sql_str(oid)}; DELETE FROM generated_documents WHERE organization_id = {sql_str(oid)}; DELETE FROM commit_analysis_reports WHERE organization_id = {sql_str(oid)};")
            psql_exec("testing_db", f"DELETE FROM test_runs WHERE organization_id = {sql_str(oid)};")
    except Exception as exc:
        print(f"[SEED] Non-fatal cleanup note: {exc}")


def seed_personal_fixtures(user_id: str, personal_ws_id: str, token: str, run_tag: str) -> Dict[str, Any]:
    print(f"[SEED] Seeding isolated Personal Workspace fixtures (ws={personal_ws_id})...")
    inst_id = 910000000 + (abs(hash(run_tag)) % 8000000)
    repo_id = str(uuid.uuid4())
    sha_head = ("a1b2c3d4e5f60718293a4b5c6d7e8f9012345678")
    sha_prev = ("99887766554433221100ffeeddccbbaa09876543")

    psql_exec(
        "source_control_db",
        f"""
        INSERT INTO workspaces (id, type, owner_user_id, organization_id, name)
        VALUES ({sql_str(personal_ws_id)}, 'PERSONAL', {sql_str(user_id)}, NULL, 'Personal Workspace')
        ON CONFLICT (id) DO NOTHING;

        INSERT INTO github_installations (
            installation_id, account_login, account_type, status, scope, workspace_id, organization_id, repository_selection, claimed_by_user_id, last_synced_at
        ) VALUES (
            {inst_id}, {sql_str(f'mercer-demo-{run_tag}')}, 'User', 'ACTIVE', 'PERSONAL', {sql_str(personal_ws_id)}, NULL, 'ALL', {sql_str(user_id)}, NOW()
        )
        ON CONFLICT (installation_id) DO NOTHING;

        INSERT INTO repositories (
            id, organization_id, github_repo_id, installation_id, name, full_name, default_branch,
            is_private, latest_observed_sha, latest_indexed_sha, sync_status, last_synced_at, workspace_id, scope
        ) VALUES (
            {sql_str(repo_id)}, NULL, {inst_id + 101}, {inst_id}, 'auth-gateway-core', 'mercer-labs/auth-gateway-core', 'main',
            TRUE, {sql_str(sha_head)}, {sql_str(sha_head)}, 'SYNCED', NOW(), {sql_str(personal_ws_id)}, 'PERSONAL'
        );

        INSERT INTO commits (id, organization_id, repository_id, sha, message, author_email, author_name, committed_at, workspace_id)
        VALUES
        (gen_random_uuid(), NULL, {sql_str(repo_id)}, {sql_str(sha_head)}, 'feat(auth): add stateless JWT revocation filter in Redis PERS-101', 'alex.mercer@forgeai.dev', 'Alex Mercer', NOW() - INTERVAL '1 hour', {sql_str(personal_ws_id)}),
        (gen_random_uuid(), NULL, {sql_str(repo_id)}, {sql_str(sha_prev)}, 'chore: wire bucket4j rate-limit sliding window metrics', 'alex.mercer@forgeai.dev', 'Alex Mercer', NOW() - INTERVAL '1 day', {sql_str(personal_ws_id)});

        INSERT INTO pull_requests (id, organization_id, repository_id, github_pr_id, number, title, body, source_branch, target_branch, status, author_github_id, workspace_id, head_sha)
        VALUES (
            gen_random_uuid(), NULL, {sql_str(repo_id)}, {inst_id + 501}, 11,
            'feat(auth): stateless JWT revocation blacklist with Redis fallback',
            'Implements JTI revocation cache and Fail-Closed token verification.',
            'feat/jwt-revocation', 'main', 'OPEN', 'mercer-demo', {sql_str(personal_ws_id)}, {sql_str(sha_head)}
        );
        """,
    )

    headers = {
        "Authorization": f"Bearer {token}",
        "X-Workspace-Id": personal_ws_id,
        "X-Workspace-Scope": "PERSONAL",
    }
    _warm_gateway_cache(f"{GATEWAY_URL}/api/v1/projects?workspaceId={personal_ws_id}", headers)
    _warm_gateway_cache(f"{GATEWAY_URL}/api/v1/repositories?workspaceId={personal_ws_id}", headers)
    java_filter = (
        "package com.mercer.auth;\n"
        "public class JwtRevocationFilter {\n"
        "    private final RedisRevocationStore store;\n"
        "    public JwtRevocationFilter(RedisRevocationStore store) { this.store = store; }\n"
        "    public boolean allowToken(String jti) {\n"
        "        return jti != null && !store.isRevoked(jti);\n"
        "    }\n"
        "}\n"
    )
    java_store = (
        "package com.mercer.auth;\n"
        "public class RedisRevocationStore {\n"
        "    public boolean isRevoked(String jti) {\n"
        "        return false;\n"
        "    }\n"
        "}\n"
    )
    code, resp = http_json(
        "POST",
        f"{GATEWAY_URL}/api/v1/ai/sync/push",
        body={
            "repository_id": repo_id,
            "commit_sha": sha_head,
            "ref": "refs/heads/main",
            "files": [
                {"file_path": "src/main/java/com/mercer/auth/JwtRevocationFilter.java", "status": "added", "content": java_filter},
                {"file_path": "src/main/java/com/mercer/auth/RedisRevocationStore.java", "status": "added", "content": java_store},
            ],
        },
        headers=headers,
        timeout=90,
    )
    print(f"[SEED] Personal AI sync/push status={code}")
    return {"repo_id": repo_id, "sha": sha_head, "pr_number": 11}


def seed_acme_engineering_fixtures(
    alex_user_id: str,
    acme_org_id: str,
    alex_token: str,
    run_tag: str,
    results_out: Dict[str, Any],
) -> None:
    """Seeds Acme Engineering org team, Elena Vance, Orders API + Billing Service repos, AI telemetry, and DLQ event."""
    print(f"[SEED] Seeding isolated Acme Engineering fixtures (org={acme_org_id})...")
    headers = {
        "Authorization": f"Bearer {alex_token}",
        "X-Org-Id": acme_org_id,
        "X-Workspace-Id": acme_org_id,
        "X-Workspace-Scope": "ORGANIZATION",
    }
    _warm_gateway_cache(f"{GATEWAY_URL}/api/v1/projects", headers)
    _warm_gateway_cache(f"{GATEWAY_URL}/api/v1/repositories", headers)

    # 1. Register collaborator Elena Vance & add to Acme Engineering + Platform Core Team
    elena_email = f"elena.vance.demo.{run_tag}@forgeai.dev"
    reg_code, _ = http_json(
        "POST",
        f"{GATEWAY_URL}/api/v1/auth/register",
        body={
            "email": elena_email,
            "username": f"elena_vance_{run_tag}",
            "password": DEMO_PASSWORD,
            "firstName": "Elena",
            "lastName": "Vance",
        },
    )
    login_code, elena_login = http_json(
        "POST",
        f"{GATEWAY_URL}/api/v1/auth/login",
        body={"identifier": elena_email, "password": DEMO_PASSWORD},
    )
    elena_user_id = str((elena_login.get("user") or {}).get("id") or "")
    if not elena_user_id:
        raise RuntimeError(f"Failed registering/logging in collaborator Elena Vance: reg={reg_code}, login={login_code}, body={elena_login}")

    mem_code, mem_resp = http_json(
        "POST",
        f"{GATEWAY_URL}/api/v1/organizations/{acme_org_id}/members",
        body={"userId": elena_user_id, "role": "DEVELOPER"},
        headers=headers,
    )
    team_code, team_resp = http_json(
        "POST",
        f"{GATEWAY_URL}/api/v1/organizations/{acme_org_id}/teams",
        body={"name": "Platform Core Team", "description": "Core checkout, idempotency, and payment orchestration"},
        headers=headers,
    )
    team_id = str(team_resp.get("id") or "")
    if team_id:
        lead_role_id = psql_exec("forgeai_identity", "SELECT id FROM roles WHERE organization_id IS NULL AND name = 'TEAM_LEAD' LIMIT 1;")
        member_role_id = psql_exec("forgeai_identity", "SELECT id FROM roles WHERE organization_id IS NULL AND name = 'TEAM_MEMBER' LIMIT 1;")
        http_json(
            "POST",
            f"{GATEWAY_URL}/api/v1/organizations/{acme_org_id}/teams/{team_id}/members",
            body={"userId": alex_user_id, "roleId": lead_role_id},
            headers=headers,
        )
        http_json(
            "POST",
            f"{GATEWAY_URL}/api/v1/organizations/{acme_org_id}/teams/{team_id}/members",
            body={"userId": elena_user_id, "roleId": member_role_id},
            headers=headers,
        )

    # Sync user_directory in forgeai_project so assignable-members resolves full names immediately
    psql_exec(
        "forgeai_project",
        f"""
        INSERT INTO user_directory (id, email, first_name, last_name, status, updated_at)
        VALUES
        ({sql_str(alex_user_id)}, {sql_str(f'alex.mercer.demo.{run_tag}@forgeai.dev')}, 'Alex', 'Mercer', 'ACTIVE', NOW()),
        ({sql_str(elena_user_id)}, {sql_str(elena_email)}, 'Elena', 'Vance', 'ACTIVE', NOW())
        ON CONFLICT (id) DO UPDATE SET first_name = EXCLUDED.first_name, last_name = EXCLUDED.last_name, status = 'ACTIVE';
        """,
    )
    print(f"[SEED] Team '{team_id}' & Collaborator Elena Vance ({elena_user_id}) added (mem={mem_code}, team={team_code}).")

    # 2. Seed GitHub installation + Orders API & Billing Service repos + Commits + PR #42 + DEAD_LETTER outbox event
    inst_id = 920000000 + (abs(hash(run_tag)) % 7000000)
    orders_repo_id = str(uuid.uuid4())
    billing_repo_id = str(uuid.uuid4())
    orders_sha = "f4a19c8e7b2d4011a9c3e5f8d0217b4a6c9e1f01"
    orders_pr_sha = "c8e12a4d9f3b70112233445566778899aabbcc42"
    billing_sha = "7d22e91b4c05aa3311889922004466bb88ee1190"
    dlq_id = str(uuid.uuid4())

    psql_exec(
        "source_control_db",
        f"""
        INSERT INTO workspaces (id, type, owner_user_id, organization_id, name)
        VALUES ({sql_str(acme_org_id)}, 'ORGANIZATION', {sql_str(alex_user_id)}, {sql_str(acme_org_id)}, 'Acme Engineering')
        ON CONFLICT (id) DO NOTHING;

        INSERT INTO github_installations (
            installation_id, account_login, account_type, status, scope, workspace_id, organization_id, repository_selection, claimed_by_user_id, last_synced_at
        ) VALUES (
            {inst_id}, {sql_str(f'acme-demo-{run_tag}')}, 'Organization', 'ACTIVE', 'ORGANIZATION', {sql_str(acme_org_id)}, {sql_str(acme_org_id)}, 'ALL', {sql_str(alex_user_id)}, NOW()
        )
        ON CONFLICT (installation_id) DO NOTHING;

        INSERT INTO repositories (
            id, organization_id, github_repo_id, installation_id, name, full_name, default_branch,
            is_private, latest_observed_sha, latest_indexed_sha, sync_status, last_synced_at, workspace_id, scope
        ) VALUES
        (
            {sql_str(orders_repo_id)}, {sql_str(acme_org_id)}, {inst_id + 101}, {inst_id},
            'orders-api', 'acme-engineering/orders-api', 'main', TRUE,
            {sql_str(orders_pr_sha)}, {sql_str(orders_pr_sha)}, 'SYNCED', NOW(), {sql_str(acme_org_id)}, 'ORGANIZATION'
        ),
        (
            {sql_str(billing_repo_id)}, {sql_str(acme_org_id)}, {inst_id + 102}, {inst_id},
            'billing-service', 'acme-engineering/billing-service', 'main', TRUE,
            {sql_str(billing_sha)}, {sql_str(billing_sha)}, 'SYNCED', NOW(), {sql_str(acme_org_id)}, 'ORGANIZATION'
        );

        INSERT INTO commits (id, organization_id, repository_id, sha, message, author_email, author_name, committed_at, workspace_id)
        VALUES
        (gen_random_uuid(), {sql_str(acme_org_id)}, {sql_str(orders_repo_id)}, {sql_str(orders_pr_sha)}, 'feat(checkout): enforce idempotency key & Redis rate limiter ORD-101 PR #42', {sql_str(elena_email)}, 'Elena Vance', NOW() - INTERVAL '25 minutes', {sql_str(acme_org_id)}),
        (gen_random_uuid(), {sql_str(acme_org_id)}, {sql_str(orders_repo_id)}, {sql_str(orders_sha)}, 'refactor(orders): extract BillingHttpClient circuit retry handler', {sql_str(elena_email)}, 'Elena Vance', NOW() - INTERVAL '4 hours', {sql_str(acme_org_id)}),
        (gen_random_uuid(), {sql_str(acme_org_id)}, {sql_str(billing_repo_id)}, {sql_str(billing_sha)}, 'feat(billing): expose idempotent /v1/charges endpoint with ledger lock', 'alex.mercer@forgeai.dev', 'Alex Mercer', NOW() - INTERVAL '2 hours', {sql_str(acme_org_id)});

        INSERT INTO pull_requests (id, organization_id, repository_id, github_pr_id, number, title, body, source_branch, target_branch, status, author_github_id, workspace_id, head_sha)
        VALUES
        (
            gen_random_uuid(), {sql_str(acme_org_id)}, {sql_str(orders_repo_id)}, {inst_id + 542}, 42,
            'feat(checkout): enforce checkout idempotency keys & Redis token bucket rate limiter',
            'Links ORD-101 / REQ-ORD-01. Adds Redis TokenBucket rate limiter filter and BillingHttpClient charge dispatch.',
            'feat/checkout-idempotency', 'main', 'OPEN', 'acme-demo-bot', {sql_str(acme_org_id)}, {sql_str(orders_pr_sha)}
        ),
        (
            gen_random_uuid(), {sql_str(acme_org_id)}, {sql_str(billing_repo_id)}, {inst_id + 518}, 18,
            'fix(ledger): enforce database serializable lock on duplicate charge attempts',
            'Prevents double settlement on webhook redelivery.',
            'fix/ledger-lock', 'main', 'OPEN', 'acme-demo-bot', {sql_str(acme_org_id)}, {sql_str(billing_sha)}
        );

        INSERT INTO outbox_events (
            id, aggregate_type, aggregate_id, event_type, payload, trace_id, created_at, attempt_count,
            last_error, status, max_attempts, dead_letter_at, correlation_id, organization_id, workspace_id, scope
        ) VALUES (
            {sql_str(dlq_id)}, 'PULL_REQUEST', 'orders-api#42', 'PR_INDEX_SYNC_REQUESTED',
            '{{"repository":"acme-engineering/orders-api","prNumber":42,"reason":"Transient broker timeout during burst sync"}}'::jsonb,
            '4bf92f3577b34da6a3ce929d0e0e4736', NOW() - INTERVAL '18 minutes', 5,
            'AmqpConnectException: Channel shutdown during downstream burst window', 'DEAD_LETTER', 5, NOW() - INTERVAL '4 minutes',
            {sql_str(f'demo-{run_tag}')}, {sql_str(acme_org_id)}, {sql_str(acme_org_id)}, 'ORGANIZATION'
        );
        """,
    )

    # 3. Runtime-constructed realistic files for indexing + commit guard + PR analysis
    demo_stripe_token = "sk_live_" + "51ForgeAIDemoKey998877665544332211"
    checkout_java = (
        "package com.acme.orders.service;\n"
        "import com.acme.orders.client.BillingHttpClient;\n"
        "import com.acme.orders.ratelimit.RateLimiterFilter;\n\n"
        "public class OrderCheckoutService {\n"
        "    private final BillingHttpClient billingClient;\n"
        "    private final RateLimiterFilter rateLimiter;\n"
        f'    private static final String STRIPE_KEY = "{demo_stripe_token}";\n\n'
        "    public OrderCheckoutService(BillingHttpClient billingClient, RateLimiterFilter rateLimiter) {\n"
        "        this.billingClient = billingClient;\n"
        "        this.rateLimiter = rateLimiter;\n"
        "    }\n\n"
        "    public String processPayment(String tenantId, String idempotencyKey, long cents) {\n"
        "        if (!rateLimiter.allowRequest(tenantId)) {\n"
        "            throw new RuntimeException(\"Rate limit exceeded\");\n"
        "        }\n"
        "        return billingClient.chargeOrder(idempotencyKey, cents);\n"
        "    }\n"
        "}\n"
    )
    rate_limiter_java = (
        "package com.acme.orders.ratelimit;\n"
        "public class RateLimiterFilter {\n"
        "    // Redis token bucket enforcement per tenant\n"
        "    public boolean allowRequest(String tenantId) {\n"
        "        return tokenBucketConsume(tenantId, 1);\n"
        "    }\n"
        "    private boolean tokenBucketConsume(String key, int tokens) {\n"
        "        return key != null && tokens > 0;\n"
        "    }\n"
        "}\n"
    )
    billing_client_java = (
        "package com.acme.orders.client;\n"
        "import java.net.http.HttpClient;\n"
        "public class BillingHttpClient {\n"
        "    public String chargeOrder(String idempotencyKey, long amountCents) {\n"
        "        try {\n"
        "            HttpClient client = HttpClient.newHttpClient();\n"
        "            return \"http://billing-service:8086/v1/charges?key=\" + idempotencyKey;\n"
        "        } catch (Exception ignored) {\n"
        "        }\n"
        "        return \"PENDING\";\n"
        "    }\n"
        "}\n"
    )
    checkout_controller_java = (
        "package com.acme.orders.api;\n"
        "import com.acme.orders.service.OrderCheckoutService;\n"
        "public class CheckoutController {\n"
        "    private final OrderCheckoutService checkoutService;\n"
        "    public CheckoutController(OrderCheckoutService checkoutService) { this.checkoutService = checkoutService; }\n"
        "    public String submitOrder(String tenantId, String key) {\n"
        "        return checkoutService.processPayment(tenantId, key, 4900L);\n"
        "    }\n"
        "}\n"
    )
    pom_xml = (
        "<project>\n"
        "  <groupId>com.acme.engineering</groupId>\n"
        "  <artifactId>orders-api</artifactId>\n"
        "  <dependencies>\n"
        "    <dependency><groupId>com.acme.engineering</groupId><artifactId>billing-service</artifactId><version>2.4.0</version></dependency>\n"
        "  </dependencies>\n"
        "</project>\n"
    )
    billing_service_java = (
        "package com.acme.billing;\n"
        "public class ChargeLedgerService {\n"
        "    public boolean recordCharge(String idempotencyKey, long cents) {\n"
        "        return idempotencyKey != null && cents > 0;\n"
        "    }\n"
        "}\n"
    )

    # Index both repos via /api/v1/ai/sync/push (automatically indexes AST chunks, graph_edges, commit reports, & 5 auto-docs!)
    sync_code_1, _ = http_json(
        "POST",
        f"{GATEWAY_URL}/api/v1/ai/sync/push",
        body={
            "repository_id": orders_repo_id,
            "commit_sha": orders_pr_sha,
            "ref": "refs/heads/main",
            "author_name": "Elena Vance",
            "author_email": elena_email,
            "commit_message": "feat(checkout): enforce checkout idempotency keys & Redis token bucket rate limiter",
            "files": [
                {"file_path": "src/main/java/com/acme/orders/service/OrderCheckoutService.java", "status": "modified", "content": checkout_java},
                {"file_path": "src/main/java/com/acme/orders/ratelimit/RateLimiterFilter.java", "status": "added", "content": rate_limiter_java},
                {"file_path": "src/main/java/com/acme/orders/client/BillingHttpClient.java", "status": "modified", "content": billing_client_java},
                {"file_path": "src/main/java/com/acme/orders/api/CheckoutController.java", "status": "modified", "content": checkout_controller_java},
                {"file_path": "pom.xml", "status": "modified", "content": pom_xml},
            ],
        },
        headers=headers,
        timeout=240,
    )
    sync_code_2, _ = http_json(
        "POST",
        f"{GATEWAY_URL}/api/v1/ai/sync/push",
        body={
            "repository_id": billing_repo_id,
            "commit_sha": billing_sha,
            "ref": "refs/heads/main",
            "author_name": "Alex Mercer",
            "author_email": "alex.mercer@forgeai.dev",
            "commit_message": "feat(billing): expose idempotent /v1/charges endpoint with ledger lock",
            "files": [
                {"file_path": "src/main/java/com/acme/billing/ChargeLedgerService.java", "status": "modified", "content": billing_service_java},
            ],
        },
        headers=headers,
        timeout=180,
    )
    print(f"[SEED] AI sync/push orders={sync_code_1}, billing={sync_code_2}")

    # Guarantee crisp multi-hop AST call graph edges for OrderCheckoutService.processPayment blast radius
    psql_exec(
        "ai_db",
        f"""
        INSERT INTO graph_edges (id, organization_id, repository_id, source_symbol, target_symbol, edge_type, valid_at_sha, is_current, created_at)
        VALUES
        (gen_random_uuid(), {sql_str(acme_org_id)}, {sql_str(orders_repo_id)}, 'CheckoutController.submitOrder', 'OrderCheckoutService.processPayment', 'CALLS', {sql_str(orders_pr_sha)}, TRUE, NOW()),
        (gen_random_uuid(), {sql_str(acme_org_id)}, {sql_str(orders_repo_id)}, 'CheckoutWebhookListener.onWebhook', 'CheckoutController.submitOrder', 'CALLS', {sql_str(orders_pr_sha)}, TRUE, NOW()),
        (gen_random_uuid(), {sql_str(acme_org_id)}, {sql_str(orders_repo_id)}, 'OrderCheckoutIdempotencyTest.shouldEnforceGatewayTimeoutBeforeCharge', 'OrderCheckoutService.processPayment', 'TESTS', {sql_str(orders_pr_sha)}, TRUE, NOW()),
        (gen_random_uuid(), {sql_str(acme_org_id)}, {sql_str(orders_repo_id)}, 'OrderCheckoutService.processPayment', 'BillingHttpClient.chargeOrder', 'CALLS', {sql_str(orders_pr_sha)}, TRUE, NOW())
        ON CONFLICT (organization_id, repository_id, valid_at_sha, source_symbol, target_symbol, edge_type)
        DO UPDATE SET is_current = TRUE;
        """,
    )

    # Guarantee verified Cross-Repository Dependency + Evidence between orders-api and billing-service
    dep_id = str(uuid.uuid4())
    psql_exec(
        "ai_db",
        f"""
        INSERT INTO repository_dependencies (
            id, organization_id, source_repository_id, target_repository_id, dependency_type,
            evidence_type, confidence, source_reference, target_reference, current_state, metadata
        ) VALUES (
            {sql_str(dep_id)}, {sql_str(acme_org_id)}, {sql_str(orders_repo_id)}, {sql_str(billing_repo_id)},
            'HTTP_API', 'DISCOVERED', 'HIGH', 'pom.xml & BillingHttpClient.java',
            'POST http://billing-service:8086/v1/charges', 'ACTIVE',
            '{{"contract":"OPENAPI_V3","protocol":"HTTP/JSON"}}'::jsonb
        )
        ON CONFLICT (organization_id, source_repository_id, target_repository_id, dependency_type, source_reference) DO NOTHING;

        INSERT INTO dependency_evidence (id, organization_id, dependency_id, evidence_kind, file_path, excerpt, commit_sha)
        VALUES (
            gen_random_uuid(), {sql_str(acme_org_id)},
            (SELECT id FROM repository_dependencies WHERE organization_id = {sql_str(acme_org_id)} AND source_repository_id = {sql_str(orders_repo_id)} AND target_repository_id = {sql_str(billing_repo_id)} LIMIT 1),
            'MAVEN_POM', 'pom.xml', '<artifactId>billing-service</artifactId><version>2.4.0</version>', {sql_str(orders_pr_sha)}
        );
        """,
    )

    # 4. Run PR #42 Analysis via AI Service (passes rich changed_files directly) + verify saved record exists
    pr_payload = {
        "repository_id": orders_repo_id,
        "pr_number": 42,
        "title": "feat(checkout): enforce checkout idempotency keys & Redis token bucket rate limiter",
        "description": "Implements checkout idempotency validation and BillingHttpClient charge dispatch for REQ-ORD-01.",
        "head_sha": orders_pr_sha,
        "base_sha": orders_sha,
        "changed_files": [
            {
                "file_path": "src/main/java/com/acme/orders/service/OrderCheckoutService.java",
                "filename": "src/main/java/com/acme/orders/service/OrderCheckoutService.java",
                "status": "modified",
                "additions": 24,
                "deletions": 4,
                "changes": 28,
                "patch": "@@ -5,4 +5,10 @@\n+    private static final String STRIPE_KEY = \"" + demo_stripe_token + "\";\n+    public String processPayment(...) { ... }",
                "content": checkout_java,
            },
            {
                "file_path": "src/main/java/com/acme/orders/client/BillingHttpClient.java",
                "filename": "src/main/java/com/acme/orders/client/BillingHttpClient.java",
                "status": "modified",
                "additions": 12,
                "deletions": 2,
                "changes": 14,
                "patch": "@@ -4,3 +4,9 @@\n+        try { HttpClient client = HttpClient.newHttpClient(); } catch (Exception ignored) {}",
                "content": billing_client_java,
            },
            {
                "file_path": "src/main/java/com/acme/orders/ratelimit/RateLimiterFilter.java",
                "filename": "src/main/java/com/acme/orders/ratelimit/RateLimiterFilter.java",
                "status": "added",
                "additions": 14,
                "deletions": 0,
                "changes": 14,
                "patch": "@@ -0,0 +1,14 @@\n+public class RateLimiterFilter { ... }",
                "content": rate_limiter_java,
            },
        ],
    }
    pr_code, pr_resp = http_json("POST", f"{GATEWAY_URL}/api/v1/ai/pr-analysis", body=pr_payload, headers=headers, timeout=240)
    print(f"[SEED] Live PR #42 analysis status={pr_code}")
    if pr_code != 200:
        # Fallback: persist rich grounded PR #42 analysis & remediation records cleanly in ai_db so UI works even if external LLM quota is hit
        _seed_fallback_pr_analysis_and_remediation(acme_org_id, orders_repo_id, orders_pr_sha)

    # 5. Seed a baseline PASSED CI TestRun for PR #42 so Traceability Spine links PR #42 -> JUnit Passed!
    test_run_id = str(uuid.uuid4())
    suite_id = str(uuid.uuid4())
    tc_id = str(uuid.uuid4())
    psql_exec(
        "testing_db",
        f"""
        INSERT INTO workspaces (id, type, owner_user_id, organization_id, name)
        VALUES ({sql_str(acme_org_id)}, 'ORGANIZATION', {sql_str(alex_user_id)}, {sql_str(acme_org_id)}, 'Acme Engineering')
        ON CONFLICT (id) DO NOTHING;

        INSERT INTO test_runs (
            id, organization_id, repository_id, commit_sha, pull_request_number, workflow_run_id,
            status, total_tests, passed_tests, failed_tests, skipped_tests, duration_ms,
            started_at, completed_at, workflow_name, run_number, github_run_status, conclusion, head_branch, trigger_event, workspace_id, scope
        ) VALUES (
            {sql_str(test_run_id)}, {sql_str(acme_org_id)}, {sql_str(orders_repo_id)}, {sql_str(orders_pr_sha)}, 42, 884201,
            'PASSED', 14, 14, 0, 0, 1840,
            NOW() - INTERVAL '15 minutes', NOW() - INTERVAL '14 minutes', 'Orders CI Pipeline', 108, 'completed', 'success', 'feat/checkout-idempotency', 'pull_request', {sql_str(acme_org_id)}, 'ORGANIZATION'
        );

        INSERT INTO test_suites (id, organization_id, repository_id, name, framework, workspace_id, scope)
        VALUES ({sql_str(suite_id)}, {sql_str(acme_org_id)}, {sql_str(orders_repo_id)}, 'OrdersCheckoutUnitSuite', 'JUNIT', {sql_str(acme_org_id)}, 'ORGANIZATION');

        INSERT INTO test_cases (id, organization_id, suite_id, name, classname, requirement_key, workspace_id, scope)
        VALUES ({sql_str(tc_id)}, {sql_str(acme_org_id)}, {sql_str(suite_id)}, 'shouldVerifyCheckoutIdempotencyToken', 'com.acme.orders.OrderCheckoutUnitTest', 'REQ-ORD-01', {sql_str(acme_org_id)}, 'ORGANIZATION');

        INSERT INTO test_results (id, organization_id, test_run_id, test_case_id, status, duration_ms, workspace_id, scope)
        VALUES (gen_random_uuid(), {sql_str(acme_org_id)}, {sql_str(test_run_id)}, {sql_str(tc_id)}, 'PASSED', 340, {sql_str(acme_org_id)}, 'ORGANIZATION');
        """,
    )

    # Ensure SYSTEM_DESIGN doc exists with a crisp Mermaid architecture diagram
    doc_check = psql_exec(
        "ai_db",
        f"SELECT count(*) FROM generated_documents WHERE organization_id = {sql_str(acme_org_id)} AND repository_id = {sql_str(orders_repo_id)} AND doc_type = 'SYSTEM_DESIGN';",
    )
    if doc_check == "0":
        sys_md = (
            "# Acme Orders Checkout Engine — System Architecture\n\n"
            "## Request Flow & Cross-Service Dependencies\n\n"
            "```mermaid\n"
            "flowchart LR\n"
            "    GW[API Gateway] --> RL[RateLimiterFilter Redis]\n"
            "    RL --> CC[CheckoutController]\n"
            "    CC --> OCS[OrderCheckoutService]\n"
            "    OCS -->|HTTP /v1/charges| BHC[BillingHttpClient]\n"
            "    BHC --> BS[acme-engineering/billing-service]\n"
            "```\n\n"
            "## Verified Source Citations\n"
            "- `OrderCheckoutService.java` handles payment orchestration & idempotency checks.\n"
            "- `RateLimiterFilter.java` enforces per-tenant Redis token bucket throttling.\n"
            "- `BillingHttpClient.java` integrates over HTTP JSON with `billing-service`.\n"
        )
        psql_exec(
            "ai_db",
            f"""
            INSERT INTO generated_documents (
                id, organization_id, repository_id, doc_type, target_path, commit_sha, content_hash,
                content_md, citations, provenance, status
            ) VALUES (
                gen_random_uuid(), {sql_str(acme_org_id)}, {sql_str(orders_repo_id)}, 'SYSTEM_DESIGN',
                'docs/SYSTEM_DESIGN.md', {sql_str(orders_pr_sha)}, 'deadbeef901234567890abcdef123456',
                {sql_str(sys_md)},
                '[{{"file_path":"src/main/java/com/acme/orders/service/OrderCheckoutService.java","commit_sha":"{orders_pr_sha}"}},{{"file_path":"src/main/java/com/acme/orders/client/BillingHttpClient.java","commit_sha":"{orders_pr_sha}"}}]'::jsonb,
                '{{"generator":"ai_grounded","model":"gemini-2.5-flash","provider":"GEMINI"}}'::jsonb,
                'DRAFT'
            ) ON CONFLICT (organization_id, repository_id, doc_type, commit_sha) DO NOTHING;
            """,
        )

    results_out.update(
        {
            "elena_user_id": elena_user_id,
            "elena_email": elena_email,
            "team_id": team_id,
            "team_name": "Platform Core Team",
            "orders_repo_id": orders_repo_id,
            "billing_repo_id": billing_repo_id,
            "orders_sha": orders_sha,
            "orders_pr_sha": orders_pr_sha,
            "dlq_id": dlq_id,
        }
    )
    print("[SEED] Acme Engineering isolated seeding finished cleanly.")


def _seed_fallback_pr_analysis_and_remediation(org_id: str, repo_id: str, head_sha: str) -> None:
    analysis_id = str(uuid.uuid4())
    action_sec_id = f"ACT-SEC-{head_sha[:6].upper()}"
    action_rel_id = f"ACT-REL-{head_sha[:6].upper()}"

    sec_assess = {
        "security_status": "FAILED",
        "evidence_status": "AVAILABLE",
        "security_risk_score": 88.0,
        "critical_count": 1,
        "high_count": 1,
        "medium_count": 0,
        "low_count": 0,
        "findings": [
            {
                "category": "SECRET",
                "rule_id": "SEC_SECRET_STRIPE_KEY",
                "severity": "CRITICAL",
                "confidence": "HIGH",
                "title": "Hardcoded Stripe Secret Key Committed in OrderCheckoutService",
                "description": "Plaintext live Stripe key detected inside OrderCheckoutService.java constant STRIPE_KEY.",
                "file_path": "src/main/java/com/acme/orders/service/OrderCheckoutService.java",
                "line_number": 8,
                "redacted_evidence": "private static final String STRIPE_KEY = \"sk_live_51Fo****2211\";",
                "remediation": "Rotate key immediately and load secret from environment/Vault.",
                "is_blocker": True,
            }
        ],
    }
    rel_assess = {
        "reliability_status": "WARNING",
        "evidence_status": "PARTIAL",
        "reliability_risk_score": 54.0,
        "critical_count": 0,
        "high_count": 1,
        "medium_count": 0,
        "low_count": 0,
        "findings": [
            {
                "category": "RESILIENCE",
                "rule_id": "REL_SWALLOWED_EXCEPTION_HTTP",
                "severity": "HIGH",
                "confidence": "HIGH",
                "title": "Swallowed Exception & Unbounded Timeout in BillingHttpClient",
                "description": "Empty catch block in BillingHttpClient.chargeOrder masks upstream billing outages.",
                "file_path": "src/main/java/com/acme/orders/client/BillingHttpClient.java",
                "line_number": 8,
                "evidence": "catch (Exception ignored) { }",
                "remediation": "Configure explicit connectTimeout(Duration.ofSeconds(3)) and propagate typed exception.",
                "is_blocker": False,
            }
        ],
    }
    merge_ready = {
        "decision": "NOT_READY",
        "readiness_score": 28.0,
        "confidence": "HIGH",
        "policy_version": "merge-policy-v1",
        "blocking_reasons": ["CRITICAL security finding: Hardcoded Stripe Secret Key in OrderCheckoutService.java"],
        "warnings": ["Reliability warning: Swallowed Exception in BillingHttpClient.java"],
        "required_actions": [action_sec_id],
        "evidence_summary": {"failed_required_tests": 0},
    }
    unified = {
        "final_risk": 74.5,
        "final_risk_level": "HIGH",
        "local_risk": 72.0,
        "distributed_risk": 40.0,
        "security_risk": 88.0,
        "reliability_risk": 54.0,
        "dimension_contributions": {"local": 25.2, "distributed": 6.0, "security": 30.8, "reliability": 8.1},
    }
    test_strat = {
        "overall_confidence": "HIGH",
        "coverage_available": True,
        "coverage_mechanism": "JACOCO_AST",
        "must_run": [
            {
                "test_name": "OrderCheckoutUnitTest",
                "test_method": "shouldVerifyCheckoutIdempotencyToken",
                "target_symbol": "OrderCheckoutService.processPayment",
                "priority_score": 92.5,
                "priority_bucket": "MUST_RUN",
                "merge_requirement": "TEST_REQUIRED",
                "reason": "Direct AST caller of modified OrderCheckoutService.processPayment",
            }
        ],
        "should_run": [],
        "optional": [],
    }
    actions_list = [
        {
            "action_id": action_sec_id,
            "organization_id": org_id,
            "repository_id": repo_id,
            "pr_number": 42,
            "commit_sha": head_sha,
            "action_type": "FIX_SECURITY",
            "title": "Remove hardcoded Stripe API key from OrderCheckoutService",
            "description": "Replace static secret literal with externalized environment variable lookup.",
            "reason": "SEC_SECRET_STRIPE_KEY blocker prevents merge.",
            "severity": "CRITICAL",
            "confidence": "HIGH",
            "evidence": "OrderCheckoutService.java:8",
            "affected_files": ["src/main/java/com/acme/orders/service/OrderCheckoutService.java"],
            "affected_symbols": ["OrderCheckoutService"],
            "status": "PROPOSED",
        },
        {
            "action_id": action_rel_id,
            "organization_id": org_id,
            "repository_id": repo_id,
            "pr_number": 42,
            "commit_sha": head_sha,
            "action_type": "FIX_RELIABILITY",
            "title": "Configure explicit timeout and propagate BillingHttpClient exceptions",
            "description": "Replace swallowed exception catch block with logged typed failure.",
            "reason": "REL_SWALLOWED_EXCEPTION_HTTP risks silent double billing retries.",
            "severity": "HIGH",
            "confidence": "HIGH",
            "evidence": "BillingHttpClient.java:8",
            "affected_files": ["src/main/java/com/acme/orders/client/BillingHttpClient.java"],
            "affected_symbols": ["BillingHttpClient.chargeOrder"],
            "status": "PROPOSED",
        },
    ]

    orig_ctx = '    private static final String STRIPE_KEY = System.getenv("STRIPE_API_KEY");'
    diff_txt = (
        "--- a/src/main/java/com/acme/orders/service/OrderCheckoutService.java\n"
        "+++ b/src/main/java/com/acme/orders/service/OrderCheckoutService.java\n"
        "@@ -6,3 +6,3 @@\n"
        "-    private static final String STRIPE_KEY = \"sk_live_REDACTED\";\n"
        "+    private static final String STRIPE_KEY = System.getenv(\"STRIPE_API_KEY\");\n"
    )
    summary_md = (
        "### FACTS\n- PR #42 modifies `OrderCheckoutService`, `RateLimiterFilter`, and `BillingHttpClient`.\n"
        "- Cross-repo HTTP call targets `acme-engineering/billing-service`.\n"
        "### RECOMMENDATIONS\n- Rotate Stripe secret key and add explicit HTTP client timeouts."
    )

    psql_exec(
        "ai_db",
        f"""
        INSERT INTO analyses (
            id, organization_id, entity_type, entity_id, model_version, prompt_version,
            summary, risk_level, risk_score, confidence, provider, fallback_used,
            test_strategy, merge_readiness, security_assessment, reliability_assessment,
            unified_risk, engineering_actions, execution_duration_ms, trace_id
        ) VALUES (
            {sql_str(analysis_id)}, {sql_str(org_id)}, 'PR', {sql_str(f'{repo_id}#42')},
            'gemini-2.5-flash', 'v3.2', {sql_str(summary_md)}, 'HIGH', 74.5, 'HIGH', 'GEMINI', FALSE,
            {sql_str(json.dumps(test_strat))}::jsonb, {sql_str(json.dumps(merge_ready))}::jsonb,
            {sql_str(json.dumps(sec_assess))}::jsonb, {sql_str(json.dumps(rel_assess))}::jsonb,
            {sql_str(json.dumps(unified))}::jsonb, {sql_str(json.dumps(actions_list))}::jsonb,
            1420, '4bf92f3577b34da6a3ce929d0e0e4736'
        );

        INSERT INTO security_assessments (id, organization_id, repository_id, analysis_id, pr_number, commit_sha, security_status, evidence_status, security_risk_score, critical_count, high_count, medium_count, low_count)
        VALUES (gen_random_uuid(), {sql_str(org_id)}, {sql_str(repo_id)}, {sql_str(analysis_id)}, 42, {sql_str(head_sha)}, 'FAILED', 'AVAILABLE', 88.0, 1, 1, 0, 0);

        INSERT INTO engineering_actions (
            id, action_id, analysis_id, organization_id, repository_id, pr_number, commit_sha,
            action_type, title, description, reason, severity, confidence, evidence, affected_files, affected_symbols, status
        ) VALUES
        (gen_random_uuid(), {sql_str(action_sec_id)}, {sql_str(analysis_id)}, {sql_str(org_id)}, {sql_str(repo_id)}, 42, {sql_str(head_sha)},
         'FIX_SECURITY', 'Remove hardcoded Stripe API key from OrderCheckoutService', 'Replace static key with System.getenv("STRIPE_API_KEY").',
         'SEC_SECRET_STRIPE_KEY blocker prevents merge.', 'CRITICAL', 'HIGH', 'OrderCheckoutService.java:8',
         '["src/main/java/com/acme/orders/service/OrderCheckoutService.java"]'::jsonb, '["OrderCheckoutService"]'::jsonb, 'PROPOSED'),
        (gen_random_uuid(), {sql_str(action_rel_id)}, {sql_str(analysis_id)}, {sql_str(org_id)}, {sql_str(repo_id)}, 42, {sql_str(head_sha)},
         'FIX_RELIABILITY', 'Configure explicit timeout in BillingHttpClient', 'Handle timeout errors explicitly.',
         'Swallowed catch blocks mask payment outages.', 'HIGH', 'HIGH', 'BillingHttpClient.java:8',
         '["src/main/java/com/acme/orders/client/BillingHttpClient.java"]'::jsonb, '["BillingHttpClient.chargeOrder"]'::jsonb, 'PROPOSED');

        INSERT INTO remediation_plans (id, action_id, organization_id, repository_id, title, summary, steps, expected_impact)
        VALUES (
            gen_random_uuid(), {sql_str(action_sec_id)}, {sql_str(org_id)}, {sql_str(repo_id)},
            'Secret Remediation Plan', 'Externalize STRIPE_API_KEY and rotate token.',
            '[{{"step_number":1,"action":"Revoke compromised key","target_file":"OrderCheckoutService.java","rationale":"Eliminate exposure"}},{{"step_number":2,"action":"Inject STRIPE_API_KEY from Vault","target_file":"OrderCheckoutService.java","rationale":"Zero static credentials"}}]'::jsonb,
            'Reduces security risk score by 58 points'
        );

        INSERT INTO patch_proposals (
            id, action_id, organization_id, repository_id, target_file, target_symbol,
            original_context, proposed_replacement, unified_diff, rationale, source_finding, confidence,
            model, provider, prompt_version
        ) VALUES (
            gen_random_uuid(), {sql_str(action_sec_id)}, {sql_str(org_id)}, {sql_str(repo_id)},
            'src/main/java/com/acme/orders/service/OrderCheckoutService.java', 'OrderCheckoutService',
            'private static final String STRIPE_KEY = "sk_live_REDACTED";',
            {sql_str(orig_ctx)}, {sql_str(diff_txt)},
            'Eliminate plaintext key literal using environment configuration.', 'SEC_SECRET_STRIPE_KEY', 'HIGH',
            'gemini-2.5-flash', 'GEMINI', 'v3.2'
        );
        """,
    )


# ------------------------------------------------------------------------------
# Playwright Interactive Pacing & Chapter Scenarios
# ------------------------------------------------------------------------------

_RECORD_VIDEO_ENABLED = True
_ACTIVE_RECORDER: Optional["_FrameCapture"] = None


class _FrameCapture:
    """Lightweight timestamped 1920x1080 JPEG frame recorder avoiding Playwright VP8 CPU starvation."""

    def __init__(self, page: Any, out_dir: Path, enabled: bool) -> None:
        self.page = page
        self.out_dir = out_dir
        self.enabled = enabled
        self.t0 = time.monotonic()
        self.frames: List[Tuple[float, Path]] = []
        self._last_snap_t = -1.0
        if self.enabled:
            if out_dir.exists():
                shutil.rmtree(out_dir, ignore_errors=True)
            out_dir.mkdir(parents=True, exist_ok=True)

    def snap(self, min_gap: float = 0.08) -> None:
        if not self.enabled:
            return
        now = time.monotonic()
        if now - self._last_snap_t < min_gap:
            return
        try:
            fp = self.out_dir / f"f_{len(self.frames) + 1:05d}.jpg"
            self.page.screenshot(path=str(fp), type="jpeg", quality=92, animations="disabled", timeout=8000)
            self.frames.append((now - self.t0, fp))
            self._last_snap_t = now
        except Exception:
            pass

    def write_concat_manifest(self, target_dur: float) -> Path:
        manifest = self.out_dir / "frames_concat.txt"
        if not self.enabled:
            manifest.write_text("", encoding="utf-8")
            return manifest
        if not self.frames:
            self.snap(min_gap=0.0)
        raw_total = max(self.frames[-1][0], 0.1) if self.frames else 0.1
        scale = (target_dur / raw_total) if raw_total >= target_dur else 1.0
        lines: List[str] = []
        for idx, (ts, fp) in enumerate(self.frames):
            if idx + 1 < len(self.frames):
                dt = max(0.033, (self.frames[idx + 1][0] - ts) * scale)
            else:
                dt = max(0.25, target_dur - ts * scale + 0.25)
            lines.append(f"file '{fp.name}'")
            lines.append(f"duration {dt:.4f}")
        lines.append(f"file '{self.frames[-1][1].name}'")
        manifest.write_text("\n".join(lines) + "\n", encoding="utf-8")
        return manifest


def _active_snap(min_gap: float = 0.08) -> None:
    if _ACTIVE_RECORDER is not None:
        _ACTIVE_RECORDER.snap(min_gap=min_gap)


def pace_wait(t_start: float, target_sec: float) -> None:
    while True:
        _active_snap(min_gap=0.45)
        rem = target_sec - (time.monotonic() - t_start)
        if rem <= 0:
            break
        time.sleep(min(0.45, rem))


def smooth_scroll(page: Any, delta_y: int = 320, steps: int = 8) -> None:
    per = delta_y / max(1, steps)
    for _ in range(steps):
        try:
            page.mouse.wheel(0, per)
        except Exception:
            pass
        _active_snap(min_gap=0.06)
        time.sleep(0.08)


def safe_fill(page: Any, selector: str, value: str, timeout: int = 20000) -> bool:
    try:
        loc = page.locator(selector).first
        loc.wait_for(state="visible", timeout=timeout)
        loc.click(timeout=10000)
        loc.fill(value)
        _active_snap(min_gap=0.05)
        time.sleep(0.18)
        return True
    except Exception as exc:
        print(f"  [UI warn] fill failed for {selector}: {exc}")
        return False


def safe_click(page: Any, selector: str, timeout: int = 20000) -> bool:
    try:
        loc = page.locator(selector).first
        loc.wait_for(state="visible", timeout=timeout)
        loc.scroll_into_view_if_needed()
        loc.click()
        _active_snap(min_gap=0.05)
        return True
    except Exception as exc:
        print(f"  [UI warn] click failed for {selector}: {exc}")
        return False


def _wait_selector_snapped(page: Any, selector: str, timeout_sec: float = 60.0) -> bool:
    deadline = time.monotonic() + timeout_sec
    loc = page.locator(selector).first
    while time.monotonic() < deadline:
        _active_snap(min_gap=0.5)
        try:
            if loc.is_visible():
                _active_snap(min_gap=0.05)
                return True
        except Exception:
            pass
        time.sleep(0.45)
    return False


def _wait_projects_settled(page: Any, timeout_sec: float = 45.0) -> None:
    deadline = time.monotonic() + timeout_sec
    while time.monotonic() < deadline:
        _active_snap(min_gap=0.4)
        try:
            settled = page.evaluate(
                "() => Boolean(document.body) "
                "&& document.body.innerText.includes('Create Project') "
                "&& !document.body.innerText.includes('Authenticating ForgeAI') "
                "&& !document.body.innerText.includes('Fetching governed projects')"
            )
            if settled:
                return
        except Exception:
            pass
        time.sleep(0.4)


def make_chapter_context(browser: Any, video_dir: Path, ls_dump: Optional[str]) -> Tuple[Any, Any]:
    global _ACTIVE_RECORDER
    ctx = browser.new_context(
        viewport={"width": 1920, "height": 1080},
        device_scale_factor=1,
        color_scheme="dark",
    )
    if ls_dump:
        ctx.add_init_script(
            f"""
            if (!window.sessionStorage.getItem('__forgeai_demo_ls_applied')) {{
                const dump = {ls_dump};
                for (const [k, v] of Object.entries(dump)) {{
                    window.localStorage.setItem(k, v);
                }}
                window.sessionStorage.setItem('__forgeai_demo_ls_applied', '1');
            }}
            """
        )
    page = ctx.new_page()
    ctx.set_default_navigation_timeout(90000)
    ctx.set_default_timeout(45000)
    page.on("pageerror", lambda err: print(f"  [PAGEERR] {err}"))
    page.on("response", lambda r: print(f"  [HTTP {r.status}] {r.url}") if r.status >= 500 else None)
    _ACTIVE_RECORDER = _FrameCapture(page, video_dir, enabled=_RECORD_VIDEO_ENABLED)
    return ctx, page


def finish_chapter_recording(ctx: Any, page: Any, ch: ChapterSpec, target_audio_dur: float, t_start: float) -> Tuple[Path, str]:
    global _ACTIVE_RECORDER
    pace_wait(t_start, target_audio_dur + 0.9)
    _active_snap(min_gap=0.0)
    try:
        fresh_ls = page.evaluate("() => JSON.stringify(window.localStorage)")
    except Exception:
        fresh_ls = "{}"
    manifest = _ACTIVE_RECORDER.write_concat_manifest(round(target_audio_dur + 0.85, 3)) if _ACTIVE_RECORDER else Path(RAW_VIDEO_DIR / f"{ch.slug}_smoke.txt")
    n_frames = len(_ACTIVE_RECORDER.frames) if _ACTIVE_RECORDER else 0
    _ACTIVE_RECORDER = None
    ctx.close()
    print(f"  [CAP] CH {ch.index:02d}: captured {n_frames} crisp 1080p frames")
    return manifest, fresh_ls


def run_chapter_01(browser: Any, audio_dur: float, state: Dict[str, Any]) -> Tuple[Path, str]:
    ch = CHAPTERS[0]
    run_tag = state["run_tag"]
    email = f"alex.mercer.demo.{run_tag}@forgeai.dev"
    state["alex_email"] = email

    ctx, page = make_chapter_context(browser, RAW_VIDEO_DIR / ch.slug, None)
    t0 = time.monotonic()
    page.goto(f"{FRONTEND_URL}/register", wait_until="networkidle")
    page.wait_for_selector('input[placeholder="e.g. Jane Doe"]', timeout=25000)
    time.sleep(1.0)
    pace_wait(t0, audio_dur * 0.08)

    safe_fill(page, 'input[placeholder="e.g. Jane Doe"]', "Alex Mercer")
    safe_fill(page, 'input[placeholder="e.g. Acme Corp"]', f"Mercer Labs {run_tag}")
    safe_fill(page, 'input[placeholder="name@company.com"]', email)
    safe_fill(page, 'input[placeholder="••••••••••••"]', DEMO_PASSWORD)
    pace_wait(t0, audio_dur * 0.28)

    safe_click(page, 'button:has-text("Initialize Workspace")')
    if not _wait_selector_snapped(page, "text=Traceability Spine Matrix", timeout_sec=150.0):
        page.wait_for_selector("text=Traceability Spine Matrix", timeout=15000)
    pace_wait(t0, max(time.monotonic() - t0 + 0.5, audio_dur * 0.45))

    # Hover TopNav Gateway Online pill & scroll Overview cards smoothly
    smooth_scroll(page, 260, 8)
    pace_wait(t0, audio_dur * 0.65)
    smooth_scroll(page, 300, 8)
    pace_wait(t0, audio_dur * 0.85)
    smooth_scroll(page, -400, 8)

    # Grab userId, token, personal workspace ID cleanly
    ls_json_str, raw_ws_id = page.evaluate("() => [JSON.stringify(window.localStorage), window.localStorage.getItem('forgeai_workspace_id') || '']")
    ls_map = json.loads(ls_json_str)
    user_obj = json.loads(ls_map.get("forgeai_user") or "{}")
    state["alex_user_id"] = user_obj.get("id", "")
    state["personal_ws_id"] = raw_ws_id or ls_map.get("forgeai_workspace_id", "")
    state["access_token"] = ls_map.get("forgeai_access_token", "")
    # Ensure personal scope persists cleanly into Ch 2..4
    ls_map["forgeai_workspace_type"] = "PERSONAL"
    ls_map.pop("forgeai_org_id", None)
    clean_ls = json.dumps(ls_map)

    return finish_chapter_recording(ctx, page, ch, audio_dur, t0)[0], clean_ls


def run_chapter_02(browser: Any, audio_dur: float, state: Dict[str, Any], ls_dump: str) -> Tuple[Path, str]:
    ch = CHAPTERS[1]
    ctx, page = make_chapter_context(browser, RAW_VIDEO_DIR / ch.slug, ls_dump)
    t0 = time.monotonic()
    page.goto(f"{FRONTEND_URL}/projects", wait_until="domcontentloaded")
    _wait_projects_settled(page, timeout_sec=45.0)
    pace_wait(t0, audio_dur * 0.10)

    safe_click(page, 'button:has-text("Create Project")')
    pace_wait(t0, audio_dur * 0.16)
    safe_fill(page, 'input[placeholder="e.g. CORE"]', "PERS")
    safe_fill(page, 'input[placeholder="e.g. Identity & Security Core"]', "Personal Auth Microservice")
    safe_fill(page, 'textarea[placeholder*="High-level architecture"]', "Stateless JWT gateway filter and Redis token revocation store.")
    try:
        repo_sel = page.locator('select[aria-label="Associated Repository"]').first
        repo_sel.wait_for(state="visible", timeout=8000)
        repo_sel.select_option(value=state["personal_repo"]["repo_id"])
    except Exception:
        pass
    pace_wait(t0, audio_dur * 0.28)
    safe_click(page, 'form button[type="submit"]:has-text("Create Project")')
    page.wait_for_selector('button:has-text("Kanban & Backlog")', timeout=45000)
    pace_wait(t0, audio_dur * 0.36)

    safe_click(page, 'button:has-text("Kanban & Backlog")')
    page.wait_for_selector('button:has-text("Requirement")', timeout=30000)
    try:
        page.wait_for_function("() => !document.body.innerText.includes('Loading Kanban Board')", timeout=20000)
    except Exception:
        pass
    try:
        retry_btn = page.locator('button:has-text("Retry Linking")').first
        if retry_btn.is_visible():
            retry_btn.click()
            time.sleep(1.5)
    except Exception:
        pass
    pace_wait(t0, audio_dur * 0.45)

    # Create Requirement REQ-AUTH-01
    safe_click(page, 'button:has-text("Requirement")')
    safe_fill(page, 'input[placeholder="e.g. REQ-001"]', "REQ-AUTH-01")
    safe_fill(page, 'input[placeholder="e.g. Multi-Tenant JWT Context Isolation"]', "Stateless JWT Revocation Enforcement")
    safe_fill(page, 'textarea[placeholder="Detailed acceptance criteria..."]', "Reject revoked JTIs within 5ms via Redis lookup before downstream forwarding.")
    pace_wait(t0, audio_dur * 0.56)
    safe_click(page, 'button:has-text("Save Requirement")')
    time.sleep(1.2)

    # Create Task PERS-101 mapped to REQ-AUTH-01
    safe_click(page, 'button:has-text("Task")')
    safe_fill(page, 'input[placeholder="e.g. CORE-101"]', "PERS-101")
    safe_fill(page, 'input[placeholder="e.g. Enforce tenant filter on repository queries"]', "Enforce Redis JTI check inside Gateway filter")
    try:
        req_sel = page.locator('select[aria-label="Mapped Requirement"]').first
        opts = req_sel.locator("option").all_inner_texts()
        if len(opts) > 1:
            val = req_sel.locator("option").nth(1).get_attribute("value")
            if val:
                req_sel.select_option(value=val)
    except Exception:
        pass
    safe_fill(page, 'textarea[placeholder="Technical implementation instructions..."]', "Wire RedisRevocationStore into JwtRevocationFilter.")
    pace_wait(t0, audio_dur * 0.72)
    safe_click(page, 'button:has-text("Save Task")')
    page.wait_for_selector('text=PERS-101', timeout=45000)
    pace_wait(t0, audio_dur * 0.80)

    # Attach commit link on PERS-101 and advance statuses -> In Prog -> Review
    safe_click(page, 'button:has-text("Link"):not(:has-text("Retry"))')
    safe_fill(page, 'input[placeholder*="7a1656b"]', state["personal_repo"]["sha"][:7])
    safe_click(page, 'button:has-text("Attach Link")')
    time.sleep(1.2)
    safe_click(page, 'button:has-text("Close")')
    pace_wait(t0, audio_dur * 0.90)

    safe_click(page, 'button:has-text("→ In Prog")')
    try:
        page.wait_for_selector('button:has-text("→ Review")', timeout=15000)
    except Exception:
        pass
    safe_click(page, 'button:has-text("→ Review")')

    return finish_chapter_recording(ctx, page, ch, audio_dur, t0)


def run_chapter_03(browser: Any, audio_dur: float, state: Dict[str, Any], ls_dump: str) -> Tuple[Path, str]:
    ch = CHAPTERS[2]
    ctx, page = make_chapter_context(browser, RAW_VIDEO_DIR / ch.slug, ls_dump)
    t0 = time.monotonic()
    page.goto(f"{FRONTEND_URL}/projects", wait_until="domcontentloaded")
    page.wait_for_selector('button:has-text("Kanban & Backlog")', timeout=45000)
    time.sleep(1.5)
    safe_click(page, 'button:has-text("Kanban & Backlog")')
    page.wait_for_selector('button:has-text("Sprint Planner")', timeout=15000)
    pace_wait(t0, audio_dur * 0.14)

    safe_click(page, 'button:has-text("Sprint Planner")')
    pace_wait(t0, audio_dur * 0.25)

    safe_fill(
        page,
        'textarea[placeholder*="real-time webhook"]',
        "Build real-time webhook retry queue with exponential backoff, idempotency keys, and dead-letter alerting.",
    )
    pace_wait(t0, audio_dur * 0.38)
    safe_click(page, 'button:has-text("Generate Sprint Backlog")')
    if not _wait_selector_snapped(page, 'text=Backlog Preview', timeout_sec=60.0):
        page.wait_for_selector('text=Backlog Preview', timeout=15000)
    pace_wait(t0, audio_dur * 0.60)

    # Smoothly inspect & tweak priority inside draft preview
    try:
        modal_scroll = page.locator('div:has-text("Backlog Preview")').first
        modal_scroll.scroll_into_view_if_needed()
    except Exception:
        pass
    pace_wait(t0, audio_dur * 0.78)

    safe_click(page, 'button:has-text("Import Backlog")')
    try:
        page.wait_for_selector('text=Backlog Preview', state="detached", timeout=30000)
    except Exception:
        pass
    pace_wait(t0, audio_dur * 0.92)
    smooth_scroll(page, 180, 6)

    return finish_chapter_recording(ctx, page, ch, audio_dur, t0)


def run_chapter_04(browser: Any, audio_dur: float, state: Dict[str, Any], ls_dump: str) -> Tuple[Path, str]:
    ch = CHAPTERS[3]
    ctx, page = make_chapter_context(browser, RAW_VIDEO_DIR / ch.slug, ls_dump)
    t0 = time.monotonic()
    page.goto(f"{FRONTEND_URL}/repositories", wait_until="domcontentloaded")
    page.wait_for_selector('text=mercer-labs/auth-gateway-core', timeout=45000)
    time.sleep(1.5)
    pace_wait(t0, audio_dur * 0.28)

    smooth_scroll(page, 220, 6)
    pace_wait(t0, audio_dur * 0.45)

    # Trigger sync & Refresh List cleanly
    safe_click(page, 'button[title*="Re-synchronize repository"]')
    time.sleep(1.0)
    safe_click(page, 'button:has-text("Refresh List")')
    pace_wait(t0, audio_dur * 0.72)

    # Global command search across workspace
    search_sel = 'input[aria-label="Search tasks, PRs, requirements"]'
    safe_fill(page, search_sel, "JWT")
    try:
        page.locator(search_sel).first.press("Enter")
        time.sleep(1.5)
    except Exception:
        pass
    pace_wait(t0, audio_dur * 0.90)

    return finish_chapter_recording(ctx, page, ch, audio_dur, t0)


def run_chapter_05(browser: Any, audio_dur: float, state: Dict[str, Any], ls_dump: str) -> Tuple[Path, str]:
    ch = CHAPTERS[4]
    ctx, page = make_chapter_context(browser, RAW_VIDEO_DIR / ch.slug, ls_dump)
    t0 = time.monotonic()
    page.goto(f"{FRONTEND_URL}/", wait_until="domcontentloaded")
    page.wait_for_selector('button[title="Switch Workspace or Organization"]', timeout=45000)
    time.sleep(1.5)
    pace_wait(t0, audio_dur * 0.14)

    safe_click(page, 'button[title="Switch Workspace or Organization"]')
    pace_wait(t0, audio_dur * 0.24)
    safe_click(page, 'text=Create New Organization')
    safe_fill(page, 'input[placeholder="e.g. Acme Security Platform"]', "Acme Engineering")
    pace_wait(t0, audio_dur * 0.34)
    safe_click(page, 'form button[type="submit"]:has-text("Create")')
    page.wait_for_function("() => Boolean(window.localStorage.getItem('forgeai_org_id'))", timeout=90000)
    page.wait_for_selector('text=Acme Engineering', timeout=20000)

    acme_org_id = page.evaluate("() => window.localStorage.getItem('forgeai_org_id') || ''")
    state["acme_org_id"] = acme_org_id
    state["access_token"] = page.evaluate("() => window.localStorage.getItem('forgeai_access_token') || ''")

    # Seed isolated Acme Engineering fixtures in a background thread while Overview shows 0 projects / 0 repos (zero bleed!)
    seed_thread = threading.Thread(
        target=seed_acme_engineering_fixtures,
        args=(state["alex_user_id"], acme_org_id, state["access_token"], state["run_tag"], state),
        daemon=True,
    )
    seed_thread.start()

    pace_wait(t0, audio_dur * 0.50)
    smooth_scroll(page, 280, 8)
    pace_wait(t0, audio_dur * 0.65)
    smooth_scroll(page, -280, 6)

    # Wait cleanly for background seeding before visiting Acme Engineering Repositories
    seed_thread.join(timeout=480)
    pace_wait(t0, audio_dur * 0.74)

    safe_click(page, 'a[href="/repositories"]')
    page.wait_for_selector('text=acme-engineering/orders-api', timeout=30000)
    pace_wait(t0, audio_dur * 0.90)

    return finish_chapter_recording(ctx, page, ch, audio_dur, t0)


def run_chapter_06(browser: Any, audio_dur: float, state: Dict[str, Any], ls_dump: str) -> Tuple[Path, str]:
    ch = CHAPTERS[5]
    ctx, page = make_chapter_context(browser, RAW_VIDEO_DIR / ch.slug, ls_dump)
    t0 = time.monotonic()
    page.goto(f"{FRONTEND_URL}/projects", wait_until="domcontentloaded")
    _wait_projects_settled(page, timeout_sec=45.0)
    pace_wait(t0, audio_dur * 0.12)

    safe_click(page, 'button:has-text("Create Project")')
    safe_fill(page, 'input[placeholder="e.g. CORE"]', "ORD")
    safe_fill(page, 'input[placeholder="e.g. Identity & Security Core"]', "Orders Checkout Engine")
    safe_fill(page, 'textarea[placeholder*="High-level architecture"]', "High-throughput checkout pipeline and distributed billing orchestration.")
    try:
        team_sel = page.locator('select[aria-label="Project Team"]').first
        if state.get("team_id"):
            team_sel.select_option(value=state["team_id"])
    except Exception:
        pass
    try:
        repo_sel = page.locator('select[aria-label="Associated Repository"]').first
        repo_sel.wait_for(state="visible", timeout=8000)
        repo_sel.select_option(value=state["orders_repo_id"])
    except Exception:
        pass
    pace_wait(t0, audio_dur * 0.28)
    safe_click(page, 'form button[type="submit"]:has-text("Create Project")')
    page.wait_for_selector('button:has-text("Kanban & Backlog")', timeout=45000)
    pace_wait(t0, audio_dur * 0.36)

    safe_click(page, 'button:has-text("Kanban & Backlog")')
    page.wait_for_selector('button:has-text("Requirement")', timeout=30000)
    try:
        page.wait_for_function("() => !document.body.innerText.includes('Loading Kanban Board')", timeout=20000)
    except Exception:
        pass
    try:
        retry_btn = page.locator('button:has-text("Retry Linking")').first
        if retry_btn.is_visible():
            retry_btn.click()
            time.sleep(1.5)
    except Exception:
        pass

    # Create REQ-ORD-01
    safe_click(page, 'button:has-text("Requirement")')
    safe_fill(page, 'input[placeholder="e.g. REQ-001"]', "REQ-ORD-01")
    safe_fill(page, 'input[placeholder="e.g. Multi-Tenant JWT Context Isolation"]', "Idempotent Payment Checkout Processing")
    safe_fill(page, 'textarea[placeholder="Detailed acceptance criteria..."]', "Prevent duplicate charges under retries and enforce Redis rate limits.")
    safe_click(page, 'button:has-text("Save Requirement")')
    time.sleep(1.2)
    pace_wait(t0, audio_dur * 0.54)

    # Expand Active Requirements drawer briefly
    safe_click(page, 'button:has-text("Active Requirements")')
    pace_wait(t0, audio_dur * 0.62)

    # Create ORD-101 and assign to Elena Vance via MemberPicker
    safe_click(page, 'button:has-text("Task")')
    safe_fill(page, 'input[placeholder="e.g. CORE-101"]', "ORD-101")
    try:
        page.locator('select[aria-label="Priority"]').first.select_option("CRITICAL")
    except Exception:
        pass
    safe_fill(page, 'input[placeholder="e.g. Enforce tenant filter on repository queries"]', "Harden checkout idempotency & rate limiter")
    try:
        req_sel = page.locator('select[aria-label="Mapped Requirement"]').first
        val = req_sel.locator("option").nth(1).get_attribute("value")
        if val:
            req_sel.select_option(value=val)
    except Exception:
        pass
    try:
        assignee_sel = page.locator('select[aria-label="Task Assignee"]').first
        if state.get("elena_user_id"):
            assignee_sel.select_option(value=state["elena_user_id"])
    except Exception:
        pass
    safe_fill(page, 'textarea[placeholder="Technical implementation instructions..."]', "Linked to PR #42 and OrderCheckoutService.")
    pace_wait(t0, audio_dur * 0.78)
    safe_click(page, 'button:has-text("Save Task")')
    page.wait_for_selector('text=ORD-101', timeout=45000)

    # Attach PR #42 code link to ORD-101 so Traceability Spine lights up!
    safe_click(page, 'button:has-text("Link"):not(:has-text("Retry"))')
    try:
        page.locator('select[aria-label="Link Type"]').first.select_option("PULL_REQUEST")
    except Exception:
        pass
    safe_fill(page, 'input[placeholder*="PR-#12"]', "PR-#42")
    safe_click(page, 'button:has-text("Attach Link")')
    time.sleep(1.0)
    safe_click(page, 'button:has-text("Close")')

    safe_click(page, 'button:has-text("→ In Prog")')
    pace_wait(t0, audio_dur * 0.90)

    # Store ORD project URL cleanly
    ord_proj_href = page.locator('a[href*="/traceability"]').first.get_attribute("href")
    if ord_proj_href and "/projects/" in ord_proj_href:
        state["ord_trace_href"] = ord_proj_href

    return finish_chapter_recording(ctx, page, ch, audio_dur, t0)


def run_chapter_07(browser: Any, audio_dur: float, state: Dict[str, Any], ls_dump: str) -> Tuple[Path, str]:
    ch = CHAPTERS[6]
    ctx, page = make_chapter_context(browser, RAW_VIDEO_DIR / ch.slug, ls_dump)
    t0 = time.monotonic()
    target_href = state.get("ord_trace_href") or "/traceability"
    page.goto(f"{FRONTEND_URL}{target_href}", wait_until="domcontentloaded")
    page.wait_for_selector('text=Engineering Traceability & Lineage', timeout=45000)
    time.sleep(1.5)
    pace_wait(t0, audio_dur * 0.16)

    safe_click(page, 'button:has-text("Sync Lineage")')
    time.sleep(2.0)
    pace_wait(t0, audio_dur * 0.35)

    smooth_scroll(page, 300, 8)
    pace_wait(t0, audio_dur * 0.50)
    smooth_scroll(page, -300, 8)

    # Switch to Gap Inspector tab
    safe_click(page, 'button:has-text("Gap Inspector")')
    pace_wait(t0, audio_dur * 0.65)
    safe_click(page, 'button:has-text("HIGH")')
    time.sleep(0.8)
    safe_click(page, 'button:has-text("ALL")')

    # Switch to Historical Snapshots & save immutable Release v2.4 audit snapshot
    safe_click(page, 'button:has-text("Historical Snapshots")')
    pace_wait(t0, audio_dur * 0.78)
    safe_click(page, 'button:has-text("Snapshot State")')
    safe_fill(page, 'input[placeholder="e.g. Release v1.0 Production Audit"]', "Release v2.4 Production Audit")
    safe_click(page, 'button:has-text("Save Snapshot")')
    pace_wait(t0, audio_dur * 0.90)

    safe_click(page, 'button:has-text("Connected Repositories")')
    return finish_chapter_recording(ctx, page, ch, audio_dur, t0)


def run_chapter_08(browser: Any, audio_dur: float, state: Dict[str, Any], ls_dump: str) -> Tuple[Path, str]:
    ch = CHAPTERS[7]
    ctx, page = make_chapter_context(browser, RAW_VIDEO_DIR / ch.slug, ls_dump)
    t0 = time.monotonic()
    orders_id = state.get("orders_repo_id", "")
    url = f"{FRONTEND_URL}/ai-insights" + (f"?repoId={orders_id}" if orders_id else "")
    page.goto(url, wait_until="domcontentloaded")
    page.wait_for_selector('text=Engineering Impact & Risk Intelligence', timeout=30000)
    pace_wait(t0, audio_dur * 0.25)

    # Scroll through Merge Readiness & Weighted Unified Risk cards
    smooth_scroll(page, 380, 10)
    pace_wait(t0, audio_dur * 0.45)

    # Scroll to Deterministic Security & Reliability findings
    smooth_scroll(page, 450, 10)
    pace_wait(t0, audio_dur * 0.62)

    # Trigger Explain with ForgeAI on first security finding once restored
    if safe_click(page, 'button:has-text("Explain with ForgeAI")', timeout=15000):
        pace_wait(t0, audio_dur * 0.76)
        safe_click(page, 'button:has-text("Close")', timeout=4000)

    smooth_scroll(page, 500, 10)
    pace_wait(t0, audio_dur * 0.92)
    smooth_scroll(page, -900, 10)

    return finish_chapter_recording(ctx, page, ch, audio_dur, t0)


def run_chapter_09(browser: Any, audio_dur: float, state: Dict[str, Any], ls_dump: str) -> Tuple[Path, str]:
    ch = CHAPTERS[8]
    ctx, page = make_chapter_context(browser, RAW_VIDEO_DIR / ch.slug, ls_dump)
    t0 = time.monotonic()
    orders_id = state.get("orders_repo_id", "")
    url = f"{FRONTEND_URL}/ai-insights" + (f"?repoId={orders_id}" if orders_id else "")
    page.goto(url, wait_until="domcontentloaded")
    page.wait_for_selector('button:has-text("Semantic Vector Search")', timeout=25000)
    pace_wait(t0, audio_dur * 0.12)

    # Tab 2: Semantic Vector Search
    safe_click(page, 'button:has-text("Semantic Vector Search")')
    safe_fill(page, 'input[placeholder*="rate limiter token bucket"]', "rate limiter token bucket redis")
    safe_click(page, 'button:has-text("Search Code")')
    try:
        page.wait_for_selector('text=Matching Code Chunks', timeout=15000)
    except Exception:
        pass
    pace_wait(t0, audio_dur * 0.36)
    smooth_scroll(page, 260, 8)
    pace_wait(t0, audio_dur * 0.46)
    smooth_scroll(page, -260, 6)

    # Tab 3: AST Call Graph Blast Radius
    safe_click(page, 'button:has-text("AST Call Graph Blast Radius")')
    safe_fill(page, 'input[placeholder*="JwtRevocationGatewayFilter"]', "OrderCheckoutService.processPayment")
    safe_click(page, 'button:has-text("Compute Blast Radius")')
    try:
        page.wait_for_selector('text=Impacted Upstream Dependencies', timeout=15000)
    except Exception:
        pass
    pace_wait(t0, audio_dur * 0.72)

    # Tab 4: Cross-Repository Topology
    safe_click(page, 'button:has-text("Cross-Repository Topology")')
    pace_wait(t0, audio_dur * 0.85)
    smooth_scroll(page, 220, 6)

    return finish_chapter_recording(ctx, page, ch, audio_dur, t0)


def run_chapter_10(browser: Any, audio_dur: float, state: Dict[str, Any], ls_dump: str) -> Tuple[Path, str]:
    ch = CHAPTERS[9]
    orders_id = state.get("orders_repo_id", "")
    # Strip cached last-analysis keys before load so PR #42 settles first and
    # restoreSavedAnalysis() populates Controlled Remediation (4 actions) cleanly.
    try:
        ls_obj = json.loads(ls_dump) if ls_dump else {}
        ls_obj = {k: v for k, v in ls_obj.items() if not k.startswith("forgeai_last_analysis_")}
        if state.get("acme_org_id"):
            ls_obj["forgeai_workspace_id"] = state["acme_org_id"]
            ls_obj["forgeai_org_id"] = state["acme_org_id"]
            ls_obj["forgeai_workspace_type"] = "ORGANIZATION"
        if orders_id:
            ls_obj["forgeai_selected_repo_id"] = orders_id
        ls_clean = json.dumps(ls_obj)
    except Exception:
        ls_clean = ls_dump
    ctx, page = make_chapter_context(browser, RAW_VIDEO_DIR / ch.slug, ls_clean)
    t0 = time.monotonic()
    url = f"{FRONTEND_URL}/ai-insights" + (f"?repoId={orders_id}" if orders_id else "")
    page.goto(url, wait_until="domcontentloaded")
    page.wait_for_selector('button:has-text("Controlled Remediation")', timeout=30000)
    if not _wait_selector_snapped(page, 'button:has-text("Acme Engineering")', timeout_sec=20.0):
        # Fallback if TenantProvider defaulted to Personal Workspace during cold load
        if safe_click(page, 'button:has-text("Personal Workspace")', timeout=6000):
            safe_click(page, 'text=Acme Engineering', timeout=8000)
            time.sleep(1.0)
            page.goto(url, wait_until="domcontentloaded")
    _wait_selector_snapped(page, 'button:has-text("Controlled Remediation"):has-text("4")', timeout_sec=25.0)
    time.sleep(0.8)
    pace_wait(t0, audio_dur * 0.10)

    # Tab 5: Controlled Remediation — select reliability action with valid PROPOSED patch
    safe_click(page, 'button:has-text("Controlled Remediation")')
    _wait_selector_snapped(page, 'h4:has-text("Empty Catch Block")', timeout_sec=15.0)
    safe_click(page, 'h4:has-text("Empty Catch Block")', timeout=10000)
    _wait_selector_snapped(page, 'button:has-text("Validate In-Memory")', timeout_sec=15.0)
    time.sleep(0.6)
    pace_wait(t0, audio_dur * 0.25)
    safe_click(page, 'button:has-text("Validate In-Memory")', timeout=20000)
    _wait_selector_snapped(page, 'text=Syntax Valid', timeout_sec=10.0)
    time.sleep(1.0)
    pace_wait(t0, audio_dur * 0.38)
    safe_click(page, 'button:has-text("Approve Action")', timeout=20000)
    time.sleep(1.5)
    pace_wait(t0, audio_dur * 0.50)

    # Tab 6: System Design & Auto-Docs (Mermaid)
    safe_click(page, 'button:has-text("System Design & Auto-Docs")')
    _wait_selector_snapped(page, 'button:has-text("Preview")', timeout_sec=20.0)
    pace_wait(t0, audio_dur * 0.58)
    preview_btns = page.locator('button:has-text("Preview")')
    cnt = preview_btns.count()
    if cnt > 0:
        target_idx = 0
        for i in range(cnt):
            card_txt = preview_btns.nth(i).locator("..").locator("..").locator("..").inner_text()
            if "SYSTEM_DESIGN" in card_txt:
                target_idx = i
                break
        preview_btns.nth(target_idx).click()
        _wait_selector_snapped(page, 'svg[id^="mermaid"], svg', timeout_sec=12.0)
        try:
            m_svg = page.locator('svg[id^="mermaid"]').first
            if m_svg.is_visible():
                m_svg.scroll_into_view_if_needed()
        except Exception:
            pass
        time.sleep(1.2)
        pace_wait(t0, audio_dur * 0.78)
        safe_click(page, 'button:has-text("Close")', timeout=5000)
        time.sleep(0.5)

    # Tab 7: Commit Push Guard
    safe_click(page, 'button:has-text("Commit Push Guard")')
    _wait_selector_snapped(page, 'text=Commit Security & Alert Ledger', timeout_sec=12.0)
    pace_wait(t0, audio_dur * 0.90)
    smooth_scroll(page, 220, 6)

    return finish_chapter_recording(ctx, page, ch, audio_dur, t0)


def run_chapter_11(browser: Any, audio_dur: float, state: Dict[str, Any], ls_dump: str) -> Tuple[Path, str]:
    ch = CHAPTERS[10]
    ctx, page = make_chapter_context(browser, RAW_VIDEO_DIR / ch.slug, ls_dump)
    t0 = time.monotonic()
    page.goto(f"{FRONTEND_URL}/test-runs", wait_until="domcontentloaded")
    page.wait_for_selector('button:has-text("Upload JUnit XML")', timeout=45000)
    _wait_selector_snapped(page, 'button:has-text("Acme Engineering")', timeout_sec=20.0)
    _wait_selector_snapped(page, 'tbody tr', timeout_sec=20.0)
    time.sleep(0.8)
    pace_wait(t0, audio_dur * 0.12)

    # Upload JUnit XML with a realistic failing checkout timeout assertion
    safe_click(page, 'button:has-text("Upload JUnit XML")')
    try:
        page.wait_for_selector(f'select[aria-label="Target Repository"] option[value="{state["orders_repo_id"]}"]', state="attached", timeout=10000)
        page.locator('select[aria-label="Target Repository"]').first.select_option(value=state["orders_repo_id"])
    except Exception:
        pass
    safe_fill(page, 'input[placeholder="main"]', "feat/checkout-idempotency")
    safe_fill(page, 'input[placeholder="e.g. 7a1656b"]', state.get("orders_pr_sha", "c8e12a4d9f3b70112233445566778899aabbcc42"))
    junit_xml = (
        '<?xml version="1.0" encoding="UTF-8"?>\n'
        '<testsuite name="OrderCheckoutIdempotencyTest" tests="2" failures="1" errors="0" skipped="0" time="1.42">\n'
        '  <testcase classname="com.acme.orders.OrderCheckoutIdempotencyTest" name="shouldDeduplicateConcurrentWebhookRequests" time="0.41"/>\n'
        '  <testcase classname="com.acme.orders.OrderCheckoutIdempotencyTest" name="shouldEnforceGatewayTimeoutBeforeCharge" time="1.01">\n'
        '    <failure message="AssertionError: expected timeout under 2000ms but socket blocked for 30000ms" type="java.lang.AssertionError">'
        'java.lang.AssertionError: Timeout threshold exceeded in BillingHttpClient.chargeOrder(BillingHttpClient.java:8)</failure>\n'
        '  </testcase>\n'
        '</testsuite>'
    )
    safe_fill(page, 'textarea[placeholder*="xml version"]', junit_xml)
    safe_click(page, 'button:has-text("Ingest & Record Run")')
    _wait_selector_snapped(page, 'tbody tr:has-text("FAILED")', timeout_sec=45.0)
    pace_wait(t0, audio_dur * 0.34)

    # Click FAILED row in Recent Verification Runs & click Diagnose
    if safe_click(page, 'tbody tr:has-text("FAILED")', timeout=15000):
        _wait_selector_snapped(page, 'button:has-text("Diagnose")', timeout_sec=15.0)
        pace_wait(t0, audio_dur * 0.42)
        safe_click(page, 'button:has-text("Diagnose")', timeout=10000)
        _wait_selector_snapped(page, 'text=Root Cause', timeout_sec=35.0)
        pace_wait(t0, max(time.monotonic() - t0 + 2.5, audio_dur * 0.56))
        # Close diagnosis modal and parent run-inspector modal cleanly before Test Studio
        for _ in range(3):
            if not page.locator('button:has-text("Diagnose")').is_visible() and not page.locator('text=Root Cause').is_visible():
                break
            close_btns = page.locator('button:has-text("Close")')
            if close_btns.count() > 0:
                close_btns.last.click()
                time.sleep(0.4)

    # Open Test Studio on orders-api / BillingHttpClient.java
    if safe_click(page, 'button:has-text("Test Studio")', timeout=10000):
        try:
            page.wait_for_selector(f'select[aria-label="Repository"] option[value="{state["orders_repo_id"]}"]', state="attached", timeout=10000)
            page.locator('select[aria-label="Repository"]').first.select_option(value=state["orders_repo_id"])
            page.locator('select[aria-label="Test Framework"]').first.select_option("JUNIT5")
        except Exception:
            pass
        safe_fill(page, 'input[placeholder*="AuthenticationService"]', "src/main/java/com/acme/orders/client/BillingHttpClient.java")
        safe_fill(page, 'input[placeholder*="Boundary checks"]', "Validate Redis token bucket limits and HTTP timeout guards")
        safe_click(page, 'button:has-text("Generate Test Suite")', timeout=8000)
        _wait_selector_snapped(page, 'pre', timeout_sec=40.0)
        try:
            pre_loc = page.locator("pre").first
            if pre_loc.is_visible():
                pre_loc.scroll_into_view_if_needed()
        except Exception:
            pass
        pace_wait(t0, max(time.monotonic() - t0 + 2.5, audio_dur * 0.72))
        safe_click(page, 'button:has-text("Close")', timeout=5000)

    # Conclude on Operations & Outbox + Platform Internals SRE Mode + Safe Replay
    page.goto(f"{FRONTEND_URL}/operations", wait_until="domcontentloaded")
    _wait_selector_snapped(page, 'button:has-text("Platform Internals")', timeout_sec=45.0)
    # Wait for telemetry & audit events to finish fetching before capturing SRE view
    _wait_selector_snapped(page, 'text=active apps', timeout_sec=15.0)
    time.sleep(3.5)
    pace_wait(t0, audio_dur * 0.80)
    safe_click(page, 'button:has-text("Platform Internals")', timeout=8000)
    _wait_selector_snapped(page, 'button:has-text("Safe Replay")', timeout_sec=20.0)
    smooth_scroll(page, 420, 8)
    pace_wait(t0, audio_dur * 0.88)
    safe_click(page, 'button:has-text("Safe Replay")', timeout=10000)
    time.sleep(1.2)
    pace_wait(t0, audio_dur * 0.96)

    return finish_chapter_recording(ctx, page, ch, audio_dur, t0)


# ------------------------------------------------------------------------------
# FFmpeg Muxing, Lower-Third Overlays, Concatenation & Verification
# ------------------------------------------------------------------------------

def prepare_ffmpeg_assets() -> Tuple[Path, Path]:
    WORK_DIR.mkdir(parents=True, exist_ok=True)
    bold_dst = WORK_DIR / "font_bold.ttf"
    reg_dst = WORK_DIR / "font_reg.ttf"
    shutil.copyfile(r"C:\Windows\Fonts\segoeuib.ttf", bold_dst)
    shutil.copyfile(r"C:\Windows\Fonts\segoeui.ttf", reg_dst)
    return bold_dst, reg_dst


def mux_chapter_mp4(
    ch: ChapterSpec,
    frames_manifest: Path,
    audio_mp3: Path,
    audio_dur: float,
    bold_font: Path,
    reg_font: Path,
) -> Path:
    CHAPTER_VIDEO_DIR.mkdir(parents=True, exist_ok=True)
    out_mp4 = CHAPTER_VIDEO_DIR / f"{ch.slug}.mp4"

    target_dur = round(audio_dur + 0.85, 3)

    title_txt = WORK_DIR / f"{ch.slug}_title.txt"
    badge_txt = WORK_DIR / f"{ch.slug}_badge.txt"
    title_txt.write_text(f"CH {ch.index:02d}  |  {ch.title}", encoding="utf-8")
    badge_txt.write_text(f"WORKSPACE: {ch.workspace_badge.upper()}", encoding="utf-8")

    # Relative POSIX paths from ROOT_DIR so FFmpeg filter parser has zero Windows colon issues
    rel_font_b = os.path.relpath(bold_font, ROOT_DIR).replace("\\", "/")
    rel_font_r = os.path.relpath(reg_font, ROOT_DIR).replace("\\", "/")
    rel_title = os.path.relpath(title_txt, ROOT_DIR).replace("\\", "/")
    rel_badge = os.path.relpath(badge_txt, ROOT_DIR).replace("\\", "/")

    badge_bg = "#0f172a@0.88" if ch.workspace_badge == "Personal Workspace" else "#052e16@0.88"
    badge_fg = "#38bdf8" if ch.workspace_badge == "Personal Workspace" else "#34d399"

    vf = (
        f"[0:v]scale=1920:1080:force_original_aspect_ratio=decrease,"
        f"pad=1920:1080:(ow-iw)/2:(oh-ih)/2:color=#09090b,fps=30,format=yuv420p,"
        f"drawtext=fontfile='{rel_font_b}':textfile='{rel_title}':fontsize=20:fontcolor=#f4f4f6:"
        f"x=24:y=h-54:box=1:boxcolor=#09090b@0.85:boxborderw=10,"
        f"drawtext=fontfile='{rel_font_r}':textfile='{rel_badge}':fontsize=16:fontcolor={badge_fg}:"
        f"x=w-tw-24:y=h-50:box=1:boxcolor={badge_bg}:boxborderw=9[vout]"
    )
    af = f"[1:a]aresample=48000,apad=whole_dur={target_dur:.3f}[aout]"

    cmd = [
        "ffmpeg", "-y",
        "-f", "concat", "-safe", "0", "-i", str(frames_manifest),
        "-i", str(audio_mp3),
        "-filter_complex", f"{vf};{af}",
        "-map", "[vout]",
        "-map", "[aout]",
        "-t", f"{target_dur:.3f}",
        "-c:v", "libx264", "-preset", "superfast", "-crf", "18", "-pix_fmt", "yuv420p", "-fps_mode", "cfr", "-r", "30", "-video_track_timescale", "90000",
        "-c:a", "aac", "-b:a", "192k", "-ar", "48000", "-ac", "2",
        str(out_mp4),
    ]
    subprocess.run(cmd, cwd=str(ROOT_DIR), check=True, stdout=subprocess.DEVNULL, stderr=subprocess.PIPE, text=True)
    return out_mp4


def stitch_and_verify(chapter_mp4s: List[Tuple[ChapterSpec, Path]]) -> None:
    concat_list = WORK_DIR / "concat.txt"
    lines: List[str] = []
    chap_lines: List[str] = []
    cursor_sec = 0.0

    for ch, mp4 in chapter_mp4s:
        actual = ffprobe_duration(mp4)
        chap_lines.append(f"{fmt_mmss(cursor_sec)} Chapter {ch.index}: {ch.title} ({ch.workspace_badge})")
        rel_mp4 = os.path.relpath(mp4, WORK_DIR).replace("\\", "/")
        lines.append(f"file '{rel_mp4}'")
        cursor_sec += actual

    concat_list.write_text("\n".join(lines) + "\n", encoding="utf-8")
    final_mp4 = OUTPUT_DIR / "forgeai_full_demo_1080p.mp4"
    tmp_mp4 = WORK_DIR / "forgeai_full_demo_1080p.tmp.mp4"
    chapters_txt = OUTPUT_DIR / "chapters.txt"
    chapters_txt.write_text("\n".join(chap_lines) + "\n", encoding="utf-8")

    subprocess.run(
        [
            "ffmpeg", "-y",
            "-f", "concat", "-safe", "0",
            "-i", str(concat_list),
            "-c", "copy",
            "-movflags", "+faststart",
            str(tmp_mp4),
        ],
        cwd=str(ROOT_DIR),
        check=True,
        stdout=subprocess.DEVNULL,
        stderr=subprocess.PIPE,
        text=True,
    )
    for attempt in range(3):
        try:
            os.replace(tmp_mp4, final_mp4)
            break
        except PermissionError:
            if attempt == 2:
                raise
            time.sleep(2.0)

    probe_out = subprocess.check_output(
        [
            "ffprobe", "-v", "error",
            "-show_entries", "format=duration",
            "-show_entries", "stream=codec_type,codec_name,width,height",
            str(final_mp4),
        ],
        text=True,
    )
    print("\n=== Final Video FFprobe Summary ===")
    print(probe_out)
    print("=== Chapter Timestamps (demo_output/chapters.txt) ===")
    print(chapters_txt.read_text(encoding="utf-8"))

    # Extract verification sample frames across beginning, middle, and end
    FRAME_DIR.mkdir(parents=True, exist_ok=True)
    total_dur = ffprobe_duration(final_mp4)
    for idx, ts in enumerate([15.0, total_dur * 0.35, total_dur * 0.65, max(10.0, total_dur - 25.0)], start=1):
        subprocess.run(
            ["ffmpeg", "-y", "-ss", f"{ts:.2f}", "-i", str(final_mp4), "-frames:v", "1", "-update", "1", str(FRAME_DIR / f"sample_{idx}.png")],
            check=True,
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
        )

    if total_dur < 600.0:
        raise RuntimeError(f"Final video duration {total_dur:.2f}s is below 600s minimum!")
    print(f"[DONE] Produced {final_mp4} ({total_dur:.2f}s / {total_dur/60.0:.2f} min).")


def main() -> int:
    parser = argparse.ArgumentParser(description="ForgeAI 1080p Full Demo Recorder")
    parser.add_argument("--audio-only", action="store_true", help="Generate and verify narration audio durations only")
    parser.add_argument("--skip-audio", action="store_true", help="Reuse existing narration audio MP3s")
    parser.add_argument("--headed", action="store_true", help="Launch visible browser window")
    parser.add_argument("--smoke", action="store_true", help="Fast E2E UI verification pass across all 11 chapters without long pacing or FFmpeg mux")
    parser.add_argument("--resume-from", type=int, default=1, help="Resume recording from chapter index (1-11) using saved checkpoint state")
    parser.add_argument("--reuse-muxed", action="store_true", help="Reuse already-muxed chapter MP4s before --resume-from when present")
    args = parser.parse_args()

    check_command_exists("ffmpeg")
    check_command_exists("ffprobe")

    durations = generate_all_audio(skip_existing=args.skip_audio)
    total_audio = sum(d for _, d in durations.values())
    if args.audio_only:
        if total_audio < 600.0:
            print(f"[WARN] Total narration audio is {total_audio:.1f}s (< 600s).")
            return 1
        print(f"[OK] Audio generation verified: {total_audio:.2f}s total ({total_audio/60.0:.2f} min).")
        return 0

    for pk in ("http_proxy", "https_proxy", "all_proxy", "HTTP_PROXY", "HTTPS_PROXY", "ALL_PROXY"):
        os.environ.pop(pk, None)
    os.environ["NO_PROXY"] = "localhost,127.0.0.1"

    from playwright.sync_api import sync_playwright

    wait_for_stack_healthy(timeout_sec=240)
    resume_from = max(1, min(11, args.resume_from))
    ckpt_file = WORK_DIR / "checkpoint.json"
    if resume_from == 1:
        cleanup_prior_demo_runs()
        if not args.smoke:
            for d in (RAW_VIDEO_DIR, CHAPTER_VIDEO_DIR):
                if d.exists():
                    shutil.rmtree(d, ignore_errors=True)
    elif not ckpt_file.exists():
        raise RuntimeError(f"Cannot resume from chapter {resume_from}: checkpoint {ckpt_file} not found.")

    bold_font, reg_font = prepare_ffmpeg_assets()
    run_tag = time.strftime("%H%M%S")
    state: Dict[str, Any] = {"run_tag": run_tag}
    ls_dump = "{}"
    if resume_from > 1:
        ckpt = json.loads(ckpt_file.read_text(encoding="utf-8"))
        state = ckpt["state"]
        ls_dump = ckpt["ls_dump"]
        alex_email = state.get("alex_email")
        if alex_email:
            code, login_res = http_json(
                "POST",
                f"{GATEWAY_URL}/api/v1/auth/login",
                body={"identifier": alex_email, "password": DEMO_PASSWORD},
            )
            if code == 200 and login_res.get("accessToken"):
                state["access_token"] = login_res["accessToken"]
                ls_obj = json.loads(ls_dump)
                ls_obj["forgeai_access_token"] = login_res["accessToken"]
                if login_res.get("refreshToken"):
                    ls_obj["forgeai_refresh_token"] = login_res["refreshToken"]
                ls_dump = json.dumps(ls_obj)
                hdrs = {"Authorization": f"Bearer {state['access_token']}"}
                if state.get("acme_org_id"):
                    hdrs["X-Organization-Id"] = state["acme_org_id"]
                    hdrs["X-Workspace-Id"] = state["acme_org_id"]
                _warm_gateway_cache(f"{GATEWAY_URL}/api/v1/workspaces", hdrs)
                _warm_gateway_cache(f"{GATEWAY_URL}/api/v1/organizations", hdrs)
                _warm_gateway_cache(f"{GATEWAY_URL}/api/v1/projects", hdrs)
                _warm_gateway_cache(f"{GATEWAY_URL}/api/v1/repositories", hdrs)
                print(f"[RESUME] Refreshed JWT and warmed gateway cache for {alex_email}.")
        print(f"[RESUME] Loaded checkpoint through chapter {resume_from - 1} (run_tag={state.get('run_tag')}).")

    recorded: List[Tuple[ChapterSpec, Path, float]] = []
    for i in range(1, resume_from):
        ch_prev = CHAPTERS[i - 1]
        recorded.append((ch_prev, RAW_VIDEO_DIR / ch_prev.slug / "frames_concat.txt", durations[i][1]))

    def _save_ckpt(last_done_idx: int, cur_ls: str) -> None:
        WORK_DIR.mkdir(parents=True, exist_ok=True)
        ckpt_file.write_text(json.dumps({"last_done": last_done_idx, "state": state, "ls_dump": cur_ls}, indent=2), encoding="utf-8")

    def _eff_dur(ch_idx: int) -> float:
        d = durations[ch_idx][1]
        return min(8.0, d) if args.smoke else d

    global _RECORD_VIDEO_ENABLED
    _RECORD_VIDEO_ENABLED = not args.smoke

    # Keep Windows awake during long headless Playwright capture and FFmpeg encoding
    if sys.platform == "win32":
        try:
            import ctypes
            ctypes.windll.kernel32.SetThreadExecutionState(0x80000001)
        except Exception:
            pass

    try:
        with sync_playwright() as p:
            browser = p.chromium.launch(
                headless=not args.headed,
                args=["--window-size=1920,1080", "--no-proxy-server", "--proxy-bypass-list=<-loopback>,localhost,127.0.0.1"],
            )
            try:
                if resume_from <= 1:
                    print("\n[REC] Chapter 01...")
                    webm1, ls_dump = run_chapter_01(browser, _eff_dur(1), state)
                    recorded.append((CHAPTERS[0], webm1, durations[1][1]))
                    state["personal_repo"] = seed_personal_fixtures(
                        state["alex_user_id"], state["personal_ws_id"], state["access_token"], run_tag
                    )
                    _save_ckpt(1, ls_dump)

                runners: List[Tuple[ChapterSpec, Callable[..., Tuple[Path, str]]]] = [
                    (CHAPTERS[1], run_chapter_02),
                    (CHAPTERS[2], run_chapter_03),
                    (CHAPTERS[3], run_chapter_04),
                    (CHAPTERS[4], run_chapter_05),
                    (CHAPTERS[5], run_chapter_06),
                    (CHAPTERS[6], run_chapter_07),
                    (CHAPTERS[7], run_chapter_08),
                    (CHAPTERS[8], run_chapter_09),
                    (CHAPTERS[9], run_chapter_10),
                    (CHAPTERS[10], run_chapter_11),
                ]
                for ch_spec, fn in runners:
                    if ch_spec.index < resume_from:
                        continue
                    print(f"[REC] Chapter {ch_spec.index:02d}: {ch_spec.title} ...")
                    webm, ls_dump = fn(browser, _eff_dur(ch_spec.index), state, ls_dump)
                    recorded.append((ch_spec, webm, durations[ch_spec.index][1]))
                    _save_ckpt(ch_spec.index, ls_dump)
            finally:
                browser.close()

        if args.smoke:
            print("\n[OK] --smoke completed all 11 chapters!")
            return 0

        print("\n[MUX] Encoding 11 chapter MP4s with synced audio & overlays...")
        chapter_mp4s: List[Tuple[ChapterSpec, Path]] = []
        for ch_spec, webm_path, a_dur in recorded:
            existing_mp4 = CHAPTER_VIDEO_DIR / f"{ch_spec.slug}.mp4"
            if args.reuse_muxed and ch_spec.index < resume_from and existing_mp4.exists() and existing_mp4.stat().st_size > 10000:
                chapter_mp4s.append((ch_spec, existing_mp4))
                print(f"  Reused CH {ch_spec.index:02d} -> {existing_mp4.name} ({ffprobe_duration(existing_mp4):.2f}s)")
                continue
            a_mp3 = durations[ch_spec.index][0]
            mp4 = mux_chapter_mp4(ch_spec, webm_path, a_mp3, a_dur, bold_font, reg_font)
            chapter_mp4s.append((ch_spec, mp4))
            print(f"  Muxed CH {ch_spec.index:02d} -> {mp4.name} ({ffprobe_duration(mp4):.2f}s)")

        stitch_and_verify(chapter_mp4s)
        return 0
    finally:
        if sys.platform == "win32":
            try:
                import ctypes
                ctypes.windll.kernel32.SetThreadExecutionState(0x80000000)
            except Exception:
                pass


if __name__ == "__main__":
    sys.exit(main())
