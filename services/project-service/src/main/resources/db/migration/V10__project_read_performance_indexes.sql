-- V10__project_read_performance_indexes.sql
-- Optimize batched task, requirement, code link, and repository link queries

CREATE INDEX IF NOT EXISTS idx_tasks_org_task_key_lower
    ON tasks (organization_id, LOWER(task_key));

CREATE INDEX IF NOT EXISTS idx_tasks_ws_task_key_lower
    ON tasks (workspace_id, LOWER(task_key));

CREATE INDEX IF NOT EXISTS idx_code_links_org_task
    ON code_links (organization_id, task_id);
