-- V8: Optional team linkage on projects for team-scoped task assignment authorization
ALTER TABLE projects ADD COLUMN IF NOT EXISTS team_id UUID NULL;
CREATE INDEX IF NOT EXISTS idx_projects_org_team ON projects (organization_id, team_id);
