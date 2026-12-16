-- Phase 2: Sprints, Milestones, Subtask Hierarchy, and Task Dependencies

CREATE TABLE IF NOT EXISTS sprints (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES projects(id) ON DELETE CASCADE,
    workspace_id UUID NOT NULL,
    organization_id UUID,
    name VARCHAR(255) NOT NULL,
    goal TEXT,
    status VARCHAR(32) NOT NULL DEFAULT 'PLANNED',
    start_date TIMESTAMPTZ,
    end_date TIMESTAMPTZ,
    completed_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_sprints_status CHECK (status IN ('PLANNED', 'ACTIVE', 'COMPLETED')),
    CONSTRAINT chk_sprints_workspace_tenant CHECK (
        workspace_id IS NOT NULL AND (organization_id IS NULL OR workspace_id = organization_id)
    )
);

CREATE UNIQUE INDEX IF NOT EXISTS idx_sprints_one_active_per_project
    ON sprints(project_id)
    WHERE status = 'ACTIVE';

CREATE INDEX IF NOT EXISTS idx_sprints_project_status
    ON sprints(project_id, status);

CREATE INDEX IF NOT EXISTS idx_sprints_workspace_project
    ON sprints(workspace_id, project_id);

CREATE TABLE IF NOT EXISTS milestones (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES projects(id) ON DELETE CASCADE,
    workspace_id UUID NOT NULL,
    organization_id UUID,
    title VARCHAR(255) NOT NULL,
    description TEXT,
    target_date TIMESTAMPTZ,
    status VARCHAR(32) NOT NULL DEFAULT 'OPEN',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_milestones_status CHECK (status IN ('OPEN', 'COMPLETED')),
    CONSTRAINT chk_milestones_workspace_tenant CHECK (
        workspace_id IS NOT NULL AND (organization_id IS NULL OR workspace_id = organization_id)
    )
);

CREATE INDEX IF NOT EXISTS idx_milestones_project_status
    ON milestones(project_id, status);

CREATE INDEX IF NOT EXISTS idx_milestones_workspace_project
    ON milestones(workspace_id, project_id);

ALTER TABLE tasks ADD COLUMN IF NOT EXISTS sprint_id UUID REFERENCES sprints(id) ON DELETE SET NULL;
ALTER TABLE tasks ADD COLUMN IF NOT EXISTS milestone_id UUID REFERENCES milestones(id) ON DELETE SET NULL;
ALTER TABLE tasks ADD COLUMN IF NOT EXISTS parent_task_id UUID REFERENCES tasks(id) ON DELETE SET NULL;

ALTER TABLE tasks DROP CONSTRAINT IF EXISTS chk_tasks_no_self_parent;
ALTER TABLE tasks ADD CONSTRAINT chk_tasks_no_self_parent
    CHECK (parent_task_id IS NULL OR parent_task_id <> id);

CREATE INDEX IF NOT EXISTS idx_tasks_sprint_active
    ON tasks(sprint_id) WHERE deleted_at IS NULL;

CREATE INDEX IF NOT EXISTS idx_tasks_milestone_active
    ON tasks(milestone_id) WHERE deleted_at IS NULL;

CREATE INDEX IF NOT EXISTS idx_tasks_parent_active
    ON tasks(parent_task_id) WHERE deleted_at IS NULL;

CREATE TABLE IF NOT EXISTS task_dependencies (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES projects(id) ON DELETE CASCADE,
    workspace_id UUID NOT NULL,
    organization_id UUID,
    source_task_id UUID NOT NULL REFERENCES tasks(id) ON DELETE CASCADE,
    target_task_id UUID NOT NULL REFERENCES tasks(id) ON DELETE CASCADE,
    dependency_type VARCHAR(32) NOT NULL,
    created_by UUID,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_task_dependencies_triple UNIQUE (source_task_id, target_task_id, dependency_type),
    CONSTRAINT chk_task_deps_type CHECK (dependency_type IN ('BLOCKS', 'BLOCKED_BY', 'RELATES_TO', 'DUPLICATES')),
    CONSTRAINT chk_task_deps_no_self CHECK (source_task_id <> target_task_id),
    CONSTRAINT chk_task_deps_workspace_tenant CHECK (
        workspace_id IS NOT NULL AND (organization_id IS NULL OR workspace_id = organization_id)
    )
);

CREATE INDEX IF NOT EXISTS idx_task_dependencies_source ON task_dependencies(source_task_id);
CREATE INDEX IF NOT EXISTS idx_task_dependencies_target ON task_dependencies(target_task_id);
CREATE INDEX IF NOT EXISTS idx_task_dependencies_project ON task_dependencies(project_id);
