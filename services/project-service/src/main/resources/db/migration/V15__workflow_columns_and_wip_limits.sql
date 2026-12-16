-- Phase 4: Custom Kanban Workflow Columns & WIP Limits

CREATE TABLE IF NOT EXISTS project_workflow_columns (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES projects(id) ON DELETE CASCADE,
    workspace_id UUID NOT NULL,
    organization_id UUID,
    status_key VARCHAR(32) NOT NULL,
    display_name VARCHAR(64) NOT NULL,
    position INTEGER NOT NULL,
    wip_limit INTEGER,
    is_terminal BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_project_workflow_status UNIQUE (project_id, status_key),
    CONSTRAINT chk_workflow_status_key CHECK (status_key IN ('TODO', 'IN_PROGRESS', 'IN_REVIEW', 'BLOCKED', 'DONE')),
    CONSTRAINT chk_workflow_wip_positive CHECK (wip_limit IS NULL OR wip_limit >= 1),
    CONSTRAINT chk_workflow_workspace_tenant CHECK (
        workspace_id IS NOT NULL AND (organization_id IS NULL OR workspace_id = organization_id)
    )
);

CREATE INDEX IF NOT EXISTS idx_project_workflow_columns_proj_pos
    ON project_workflow_columns(project_id, position);

INSERT INTO project_workflow_columns (id, project_id, workspace_id, organization_id, status_key, display_name, position, wip_limit, is_terminal)
SELECT gen_random_uuid(), p.id, p.workspace_id, p.organization_id, v.status_key, v.display_name, v.pos, NULL, v.is_term
FROM projects p
CROSS JOIN (
    VALUES
        ('TODO', 'To Do', 0, FALSE),
        ('IN_PROGRESS', 'In Progress', 1, FALSE),
        ('IN_REVIEW', 'In Review', 2, FALSE),
        ('BLOCKED', 'Blocked', 3, FALSE),
        ('DONE', 'Done', 4, TRUE)
) AS v(status_key, display_name, pos, is_term)
ON CONFLICT (project_id, status_key) DO NOTHING;
