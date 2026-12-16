-- Phase 3: Task Collaboration (Comments, Watchers, Activity Timeline, Attachments)

CREATE TABLE IF NOT EXISTS task_comments (
    id UUID PRIMARY KEY,
    task_id UUID NOT NULL REFERENCES tasks(id) ON DELETE CASCADE,
    project_id UUID NOT NULL REFERENCES projects(id) ON DELETE CASCADE,
    workspace_id UUID NOT NULL,
    organization_id UUID,
    author_id UUID NOT NULL,
    body TEXT NOT NULL,
    mentions_json TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    deleted_at TIMESTAMPTZ,
    CONSTRAINT chk_task_comments_workspace_tenant CHECK (
        workspace_id IS NOT NULL AND (organization_id IS NULL OR workspace_id = organization_id)
    )
);

CREATE INDEX IF NOT EXISTS idx_task_comments_task_active
    ON task_comments(task_id, created_at) WHERE deleted_at IS NULL;

CREATE INDEX IF NOT EXISTS idx_task_comments_project
    ON task_comments(project_id);

CREATE TABLE IF NOT EXISTS task_watchers (
    task_id UUID NOT NULL REFERENCES tasks(id) ON DELETE CASCADE,
    user_id UUID NOT NULL,
    project_id UUID NOT NULL REFERENCES projects(id) ON DELETE CASCADE,
    workspace_id UUID NOT NULL,
    organization_id UUID,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (task_id, user_id),
    CONSTRAINT chk_task_watchers_workspace_tenant CHECK (
        workspace_id IS NOT NULL AND (organization_id IS NULL OR workspace_id = organization_id)
    )
);

CREATE INDEX IF NOT EXISTS idx_task_watchers_user ON task_watchers(user_id);

CREATE TABLE IF NOT EXISTS task_activity_logs (
    id UUID PRIMARY KEY,
    task_id UUID NOT NULL REFERENCES tasks(id) ON DELETE CASCADE,
    project_id UUID NOT NULL REFERENCES projects(id) ON DELETE CASCADE,
    workspace_id UUID NOT NULL,
    organization_id UUID,
    actor_id UUID NOT NULL,
    action VARCHAR(64) NOT NULL,
    field_name VARCHAR(64),
    old_value TEXT,
    new_value TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_task_activity_workspace_tenant CHECK (
        workspace_id IS NOT NULL AND (organization_id IS NULL OR workspace_id = organization_id)
    )
);

CREATE INDEX IF NOT EXISTS idx_task_activity_logs_task_created
    ON task_activity_logs(task_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_task_activity_logs_project_created
    ON task_activity_logs(project_id, created_at DESC);

CREATE TABLE IF NOT EXISTS task_attachments (
    id UUID PRIMARY KEY,
    task_id UUID NOT NULL REFERENCES tasks(id) ON DELETE CASCADE,
    project_id UUID NOT NULL REFERENCES projects(id) ON DELETE CASCADE,
    workspace_id UUID NOT NULL,
    organization_id UUID,
    uploaded_by UUID NOT NULL,
    file_name VARCHAR(255) NOT NULL,
    content_type VARCHAR(255) NOT NULL,
    size_bytes BIGINT NOT NULL,
    storage_key VARCHAR(512) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_task_attachments_size CHECK (size_bytes >= 0 AND size_bytes <= 10485760),
    CONSTRAINT chk_task_attachments_workspace_tenant CHECK (
        workspace_id IS NOT NULL AND (organization_id IS NULL OR workspace_id = organization_id)
    )
);

CREATE INDEX IF NOT EXISTS idx_task_attachments_task_created
    ON task_attachments(task_id, created_at DESC);
