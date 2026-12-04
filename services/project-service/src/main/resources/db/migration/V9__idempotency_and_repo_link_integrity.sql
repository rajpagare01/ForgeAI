-- V9__idempotency_and_repo_link_integrity.sql
-- Project Service:
-- 1. Enforce project-level uniqueness for repository links even in PERSONAL workspaces (organization_id IS NULL)
-- 2. Add persistent idempotency_records table for safe client retries after timeouts/double-clicks

CREATE UNIQUE INDEX IF NOT EXISTS uq_project_repo_link_project_repo
    ON project_repository_links (project_id, repository_id);

CREATE TABLE IF NOT EXISTS idempotency_records (
    id UUID PRIMARY KEY,
    scope_key VARCHAR(255) NOT NULL,
    operation VARCHAR(64) NOT NULL,
    idempotency_key VARCHAR(255) NOT NULL,
    request_hash VARCHAR(64) NOT NULL,
    http_status INT NOT NULL,
    response_json TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_project_idempotency UNIQUE (scope_key, operation, idempotency_key)
);

CREATE INDEX IF NOT EXISTS idx_project_idempotency_created
    ON idempotency_records (created_at DESC);
