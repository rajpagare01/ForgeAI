-- V7__test_plans_manual_execution_and_case_crud.sql
-- Enterprise Testing Phase 1: Test Suite/Case CRUD, Soft Delete, Manual Test Authoring & Test Plans

-- 1. Extend test_suites
ALTER TABLE test_suites
    ADD COLUMN IF NOT EXISTS description TEXT NULL,
    ADD COLUMN IF NOT EXISTS tags_json TEXT DEFAULT '[]',
    ADD COLUMN IF NOT EXISTS priority VARCHAR(16) DEFAULT 'MEDIUM',
    ADD COLUMN IF NOT EXISTS execution_type VARCHAR(24) NOT NULL DEFAULT 'AUTOMATED',
    ADD COLUMN IF NOT EXISTS version INTEGER NOT NULL DEFAULT 1,
    ADD COLUMN IF NOT EXISTS deleted_at TIMESTAMPTZ NULL;

ALTER TABLE test_suites DROP CONSTRAINT IF EXISTS chk_test_suites_execution_type;
ALTER TABLE test_suites ADD CONSTRAINT chk_test_suites_execution_type
    CHECK (execution_type IN ('AUTOMATED', 'MANUAL'));

DROP INDEX IF EXISTS uq_test_suites_org_repo_name;
CREATE UNIQUE INDEX IF NOT EXISTS uq_test_suites_org_repo_name
    ON test_suites (organization_id, repository_id, name)
    WHERE organization_id IS NOT NULL AND deleted_at IS NULL;

DROP INDEX IF EXISTS uq_test_suites_ws_repo_name;
CREATE UNIQUE INDEX IF NOT EXISTS uq_test_suites_ws_repo_name
    ON test_suites (workspace_id, repository_id, name)
    WHERE scope = 'PERSONAL' AND deleted_at IS NULL;

CREATE INDEX IF NOT EXISTS idx_test_suites_ws_active
    ON test_suites (workspace_id, repository_id)
    WHERE deleted_at IS NULL;

-- 2. Extend test_cases
ALTER TABLE test_cases
    ADD COLUMN IF NOT EXISTS description TEXT NULL,
    ADD COLUMN IF NOT EXISTS tags_json TEXT DEFAULT '[]',
    ADD COLUMN IF NOT EXISTS priority VARCHAR(16) DEFAULT 'MEDIUM',
    ADD COLUMN IF NOT EXISTS execution_type VARCHAR(24) NOT NULL DEFAULT 'AUTOMATED',
    ADD COLUMN IF NOT EXISTS version INTEGER NOT NULL DEFAULT 1,
    ADD COLUMN IF NOT EXISTS deleted_at TIMESTAMPTZ NULL,
    ADD COLUMN IF NOT EXISTS steps_json TEXT DEFAULT '[]',
    ADD COLUMN IF NOT EXISTS expected_result TEXT NULL;

ALTER TABLE test_cases DROP CONSTRAINT IF EXISTS chk_test_cases_execution_type;
ALTER TABLE test_cases ADD CONSTRAINT chk_test_cases_execution_type
    CHECK (execution_type IN ('AUTOMATED', 'MANUAL'));

ALTER TABLE test_cases DROP CONSTRAINT IF EXISTS uq_test_cases_suite_name_class;
DROP INDEX IF EXISTS uq_test_cases_suite_name_class;
CREATE UNIQUE INDEX IF NOT EXISTS uq_test_cases_suite_name_class
    ON test_cases (suite_id, name, classname)
    WHERE deleted_at IS NULL;

CREATE INDEX IF NOT EXISTS idx_test_cases_ws_active
    ON test_cases (workspace_id, suite_id)
    WHERE deleted_at IS NULL;

-- 3. Create test_plans & test_plan_suites
CREATE TABLE IF NOT EXISTS test_plans (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id UUID NOT NULL,
    organization_id UUID NULL,
    scope VARCHAR(32) NOT NULL DEFAULT 'ORGANIZATION',
    project_id UUID NULL,
    name VARCHAR(255) NOT NULL,
    description TEXT NULL,
    target_release VARCHAR(128) NULL,
    status VARCHAR(32) NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT', 'ACTIVE', 'COMPLETED', 'ARCHIVED')),
    created_by VARCHAR(64) NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    deleted_at TIMESTAMPTZ NULL,
    CONSTRAINT chk_test_plans_scope CHECK (
        (scope = 'ORGANIZATION' AND organization_id IS NOT NULL AND workspace_id = organization_id) OR
        (scope = 'PERSONAL' AND organization_id IS NULL)
    )
);

CREATE INDEX IF NOT EXISTS idx_test_plans_ws_active
    ON test_plans (workspace_id, created_at DESC)
    WHERE deleted_at IS NULL;

CREATE INDEX IF NOT EXISTS idx_test_plans_project_active
    ON test_plans (workspace_id, project_id)
    WHERE deleted_at IS NULL AND project_id IS NOT NULL;

CREATE TABLE IF NOT EXISTS test_plan_suites (
    test_plan_id UUID NOT NULL REFERENCES test_plans(id) ON DELETE CASCADE,
    test_suite_id UUID NOT NULL REFERENCES test_suites(id) ON DELETE CASCADE,
    PRIMARY KEY (test_plan_id, test_suite_id)
);

-- 4. Link test_runs to optional test_plan_id & execution_mode
ALTER TABLE test_runs
    ADD COLUMN IF NOT EXISTS test_plan_id UUID NULL REFERENCES test_plans(id) ON DELETE SET NULL,
    ADD COLUMN IF NOT EXISTS execution_mode VARCHAR(24) NOT NULL DEFAULT 'AUTOMATED';

CREATE INDEX IF NOT EXISTS idx_test_runs_ws_plan
    ON test_runs (workspace_id, test_plan_id)
    WHERE test_plan_id IS NOT NULL;

-- 5. Allow BLOCKED status & manual execution fields on test_results
DO $$
DECLARE
    constraint_name TEXT;
BEGIN
    SELECT con.conname INTO constraint_name
    FROM pg_constraint con
    JOIN pg_class rel ON rel.oid = con.conrelid
    JOIN pg_attribute att ON att.attrelid = rel.oid AND att.attnum = ANY(con.conkey)
    WHERE rel.relname = 'test_results'
      AND con.contype = 'c'
      AND att.attname = 'status';
    IF constraint_name IS NOT NULL THEN
        EXECUTE format('ALTER TABLE test_results DROP CONSTRAINT %I', constraint_name);
    END IF;
END $$;

ALTER TABLE test_results
    ADD CONSTRAINT chk_test_results_status
    CHECK (status IN ('PASSED', 'FAILED', 'SKIPPED', 'BLOCKED'));

ALTER TABLE test_results
    ADD COLUMN IF NOT EXISTS notes TEXT NULL,
    ADD COLUMN IF NOT EXISTS executed_by VARCHAR(128) NULL,
    ADD COLUMN IF NOT EXISTS step_results_json TEXT NULL;
