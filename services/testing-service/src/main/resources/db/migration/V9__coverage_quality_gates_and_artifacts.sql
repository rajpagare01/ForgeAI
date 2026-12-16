-- V9__coverage_quality_gates_and_artifacts.sql
-- Enterprise Testing Phase 3: Coverage Ingestion, Quality Gate Policies & Test Evidence Artifacts

-- 1. Code coverage reports per test run
CREATE TABLE IF NOT EXISTS coverage_reports (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id UUID NOT NULL,
    organization_id UUID NULL,
    scope VARCHAR(32) NOT NULL DEFAULT 'ORGANIZATION',
    test_run_id UUID NOT NULL REFERENCES test_runs(id) ON DELETE CASCADE,
    repository_id UUID NOT NULL,
    commit_sha CHAR(40) NOT NULL,
    branch VARCHAR(255) NULL,
    format VARCHAR(32) NOT NULL CHECK (format IN ('JACOCO_XML', 'COBERTURA_XML', 'LCOV')),
    line_coverage_pct NUMERIC(5,2) NOT NULL DEFAULT 0,
    branch_coverage_pct NUMERIC(5,2) NOT NULL DEFAULT 0,
    method_coverage_pct NUMERIC(5,2) NOT NULL DEFAULT 0,
    lines_covered INTEGER NOT NULL DEFAULT 0,
    lines_total INTEGER NOT NULL DEFAULT 0,
    file_breakdown_json TEXT DEFAULT '[]',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_coverage_reports_scope CHECK (
        (scope = 'ORGANIZATION' AND organization_id IS NOT NULL AND workspace_id = organization_id) OR
        (scope = 'PERSONAL' AND organization_id IS NULL)
    )
);

CREATE INDEX IF NOT EXISTS idx_coverage_ws_repo_created
    ON coverage_reports (workspace_id, repository_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_coverage_ws_run
    ON coverage_reports (workspace_id, test_run_id);

-- 2. Quality gate policies per workspace/project
CREATE TABLE IF NOT EXISTS quality_gate_policies (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id UUID NOT NULL,
    organization_id UUID NULL,
    scope VARCHAR(32) NOT NULL DEFAULT 'ORGANIZATION',
    project_id UUID NULL,
    name VARCHAR(255) NOT NULL,
    min_pass_rate_pct NUMERIC(5,2) NULL,
    min_line_coverage_pct NUMERIC(5,2) NULL,
    max_coverage_drop_pct NUMERIC(5,2) NULL,
    fail_on_new_regressions BOOLEAN NOT NULL DEFAULT TRUE,
    ignore_quarantined_flaky BOOLEAN NOT NULL DEFAULT TRUE,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_quality_gate_policies_scope CHECK (
        (scope = 'ORGANIZATION' AND organization_id IS NOT NULL AND workspace_id = organization_id) OR
        (scope = 'PERSONAL' AND organization_id IS NULL)
    )
);

CREATE INDEX IF NOT EXISTS idx_quality_gates_ws_active
    ON quality_gate_policies (workspace_id, active);

-- 3. Test result evidence artifacts
CREATE TABLE IF NOT EXISTS test_result_artifacts (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id UUID NOT NULL,
    organization_id UUID NULL,
    scope VARCHAR(32) NOT NULL DEFAULT 'ORGANIZATION',
    test_run_id UUID NOT NULL REFERENCES test_runs(id) ON DELETE CASCADE,
    test_result_id UUID NOT NULL REFERENCES test_results(id) ON DELETE CASCADE,
    artifact_type VARCHAR(32) NOT NULL CHECK (artifact_type IN ('SCREENSHOT', 'TRACE_ZIP', 'HAR', 'CONSOLE_LOG', 'VIDEO', 'OTHER')),
    file_name VARCHAR(255) NOT NULL,
    content_type VARCHAR(128) NOT NULL,
    size_bytes BIGINT NOT NULL,
    storage_key VARCHAR(512) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_test_artifacts_scope CHECK (
        (scope = 'ORGANIZATION' AND organization_id IS NOT NULL AND workspace_id = organization_id) OR
        (scope = 'PERSONAL' AND organization_id IS NULL)
    )
);

CREATE INDEX IF NOT EXISTS idx_test_artifacts_ws_run_result
    ON test_result_artifacts (workspace_id, test_run_id, test_result_id);
