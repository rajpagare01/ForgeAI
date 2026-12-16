-- V12__project_task_crud_scheduling_and_labels.sql
-- Phase 1: Full CRUD, Soft Delete, Scheduling, Story Points, LexoRank & Project Labels

-- 1. Soft-delete / archive columns on projects, requirements, tasks
ALTER TABLE projects ADD COLUMN IF NOT EXISTS deleted_at TIMESTAMPTZ NULL;
ALTER TABLE projects ADD COLUMN IF NOT EXISTS archived_at TIMESTAMPTZ NULL;

CREATE INDEX IF NOT EXISTS idx_projects_ws_active
    ON projects (workspace_id)
    WHERE deleted_at IS NULL;

CREATE INDEX IF NOT EXISTS idx_projects_org_active
    ON projects (organization_id)
    WHERE deleted_at IS NULL;

ALTER TABLE requirements ADD COLUMN IF NOT EXISTS deleted_at TIMESTAMPTZ NULL;
ALTER TABLE requirements ADD COLUMN IF NOT EXISTS archived_at TIMESTAMPTZ NULL;

CREATE INDEX IF NOT EXISTS idx_requirements_proj_active
    ON requirements (project_id)
    WHERE deleted_at IS NULL;

ALTER TABLE tasks ADD COLUMN IF NOT EXISTS deleted_at TIMESTAMPTZ NULL;
ALTER TABLE tasks ADD COLUMN IF NOT EXISTS archived_at TIMESTAMPTZ NULL;

-- 2. Task type, scheduling, estimation & Kanban LexoRank columns
ALTER TABLE tasks ADD COLUMN IF NOT EXISTS task_type VARCHAR(24) NOT NULL DEFAULT 'TASK';
ALTER TABLE tasks ADD COLUMN IF NOT EXISTS start_date TIMESTAMPTZ NULL;
ALTER TABLE tasks ADD COLUMN IF NOT EXISTS due_date TIMESTAMPTZ NULL;
ALTER TABLE tasks ADD COLUMN IF NOT EXISTS story_points INTEGER NULL;
ALTER TABLE tasks ADD COLUMN IF NOT EXISTS estimated_hours NUMERIC(6,2) NULL;
ALTER TABLE tasks ADD COLUMN IF NOT EXISTS logged_hours NUMERIC(6,2) NOT NULL DEFAULT 0;
ALTER TABLE tasks ADD COLUMN IF NOT EXISTS board_rank VARCHAR(64) NOT NULL DEFAULT 'm';

ALTER TABLE tasks DROP CONSTRAINT IF EXISTS chk_tasks_type;
ALTER TABLE tasks ADD CONSTRAINT chk_tasks_type
    CHECK (task_type IN ('EPIC', 'STORY', 'TASK', 'BUG', 'CHORE'));

CREATE INDEX IF NOT EXISTS idx_tasks_proj_active
    ON tasks (project_id, status, board_rank)
    WHERE deleted_at IS NULL;

CREATE INDEX IF NOT EXISTS idx_tasks_due_active
    ON tasks (project_id, due_date)
    WHERE deleted_at IS NULL AND due_date IS NOT NULL;

-- 3. Project Labels & Task-Label Join Table
CREATE TABLE IF NOT EXISTS project_labels (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES projects(id) ON DELETE CASCADE,
    workspace_id UUID NOT NULL,
    organization_id UUID NULL,
    name VARCHAR(64) NOT NULL,
    color VARCHAR(16) NOT NULL DEFAULT '#64748b',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_project_labels_proj_name UNIQUE (project_id, name),
    CONSTRAINT chk_project_labels_workspace_tenant CHECK (
        workspace_id IS NOT NULL AND (organization_id IS NULL OR workspace_id = organization_id)
    )
);

CREATE INDEX IF NOT EXISTS idx_project_labels_ws_proj
    ON project_labels (workspace_id, project_id);

CREATE TABLE IF NOT EXISTS task_labels (
    task_id UUID NOT NULL REFERENCES tasks(id) ON DELETE CASCADE,
    label_id UUID NOT NULL REFERENCES project_labels(id) ON DELETE CASCADE,
    PRIMARY KEY (task_id, label_id)
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_task_labels_task_label
    ON task_labels (task_id, label_id);
