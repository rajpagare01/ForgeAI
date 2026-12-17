-- V12__scm_providers_check_runs_and_codeowners.sql
-- Multi-SCM provider support, GitHub/SCM PR check runs, and repository governance (CODEOWNERS + branch protection)

ALTER TABLE repositories
    ADD COLUMN IF NOT EXISTS provider VARCHAR(24) NOT NULL DEFAULT 'GITHUB';

CREATE TABLE IF NOT EXISTS pr_check_runs (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id        UUID NULL,
    organization_id     UUID NULL,
    repository_id       UUID NOT NULL,
    pull_request_number INTEGER NOT NULL,
    head_sha            VARCHAR(64) NOT NULL,
    external_check_id   VARCHAR(128) NULL,
    status              VARCHAR(32) NOT NULL DEFAULT 'COMPLETED',
    conclusion          VARCHAR(32) NULL,
    summary             TEXT NULL,
    annotations_json    TEXT NOT NULL DEFAULT '[]',
    synced_at           TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_pcr_repo FOREIGN KEY (repository_id) REFERENCES repositories (id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_pcr_repo_pr ON pr_check_runs (repository_id, pull_request_number, synced_at DESC);
CREATE INDEX IF NOT EXISTS idx_pcr_org ON pr_check_runs (organization_id);
CREATE INDEX IF NOT EXISTS idx_pcr_ws ON pr_check_runs (workspace_id);

CREATE TABLE IF NOT EXISTS repository_governance_rules (
    repository_id          UUID PRIMARY KEY,
    workspace_id           UUID NULL,
    organization_id        UUID NULL,
    codeowners_content     TEXT NULL,
    branch_protection_json TEXT NULL,
    synced_at              TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_rgr_repo FOREIGN KEY (repository_id) REFERENCES repositories (id) ON DELETE CASCADE
);
