-- V8__flakiness_quarantine_and_fingerprints.sql
-- Enterprise Testing Phase 2: Failure Fingerprinting, Flaky Detection & Quarantine

-- 1. Extend test_results with attempt tracking, flakiness flag & normalized failure fingerprint
ALTER TABLE test_results
    ADD COLUMN IF NOT EXISTS attempt_number INTEGER NOT NULL DEFAULT 1,
    ADD COLUMN IF NOT EXISTS is_flaky BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS failure_fingerprint VARCHAR(64) NULL;

CREATE INDEX IF NOT EXISTS idx_test_results_ws_case_created_v8
    ON test_results (workspace_id, test_case_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_test_results_run_fingerprint
    ON test_results (test_run_id, failure_fingerprint);

-- 2. Quarantine table for muting known flaky tests from blocking quality gates
CREATE TABLE IF NOT EXISTS test_case_quarantine (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id UUID NOT NULL,
    organization_id UUID NULL,
    scope VARCHAR(32) NOT NULL DEFAULT 'ORGANIZATION',
    test_case_id UUID NOT NULL REFERENCES test_cases(id) ON DELETE CASCADE,
    reason TEXT NULL,
    quarantined_by VARCHAR(64) NULL,
    quarantined_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    expires_at TIMESTAMPTZ NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    CONSTRAINT chk_test_case_quarantine_scope CHECK (
        (scope = 'ORGANIZATION' AND organization_id IS NOT NULL AND workspace_id = organization_id) OR
        (scope = 'PERSONAL' AND organization_id IS NULL)
    )
);

CREATE INDEX IF NOT EXISTS idx_test_case_quarantine_ws_case_active
    ON test_case_quarantine (workspace_id, test_case_id)
    WHERE active = TRUE;
