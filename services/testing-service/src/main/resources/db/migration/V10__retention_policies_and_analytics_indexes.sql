-- V10__retention_policies_and_analytics_indexes.sql
-- Enterprise Testing Phase 4: Retention Policies & Analytics Indexes

CREATE TABLE IF NOT EXISTS test_retention_policies (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id UUID NOT NULL,
    organization_id UUID NULL,
    scope VARCHAR(32) NOT NULL DEFAULT 'ORGANIZATION',
    retain_days INTEGER NOT NULL DEFAULT 90,
    retain_artifacts_days INTEGER NOT NULL DEFAULT 30,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_test_retention_policies_scope CHECK (
        (scope = 'ORGANIZATION' AND organization_id IS NOT NULL AND workspace_id = organization_id) OR
        (scope = 'PERSONAL' AND organization_id IS NULL)
    )
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_test_retention_policies_ws
    ON test_retention_policies (workspace_id);

CREATE INDEX IF NOT EXISTS idx_test_runs_ws_repo_created
    ON test_runs (workspace_id, repository_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_test_results_case_dur_created
    ON test_results (test_case_id, duration_ms, created_at DESC);
