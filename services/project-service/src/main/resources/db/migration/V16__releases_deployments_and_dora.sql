-- V16__releases_deployments_and_dora.sql
-- Release & deployment tracking, production incidents, and DORA metrics

CREATE TABLE IF NOT EXISTS deployments (
    id                       UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id             UUID NOT NULL,
    organization_id          UUID NULL,
    project_id               UUID NOT NULL,
    repository_id            UUID NULL,
    environment              VARCHAR(24) NOT NULL,
    version_tag              VARCHAR(120) NOT NULL,
    commit_sha               VARCHAR(64) NULL,
    status                   VARCHAR(24) NOT NULL DEFAULT 'PENDING',
    started_at               TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    finished_at              TIMESTAMPTZ NULL,
    deployed_by              UUID NULL,
    traceability_snapshot_id UUID NULL,
    created_at               TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_dep_project FOREIGN KEY (project_id) REFERENCES projects (id) ON DELETE CASCADE,
    CONSTRAINT chk_dep_env CHECK (environment IN ('DEV', 'STAGING', 'PRODUCTION')),
    CONSTRAINT chk_dep_status CHECK (status IN ('PENDING', 'IN_PROGRESS', 'SUCCEEDED', 'FAILED', 'ROLLED_BACK'))
);

CREATE INDEX IF NOT EXISTS idx_dep_proj_env_started ON deployments (project_id, environment, started_at DESC);
CREATE INDEX IF NOT EXISTS idx_dep_org ON deployments (organization_id);
CREATE INDEX IF NOT EXISTS idx_dep_ws ON deployments (workspace_id);

CREATE TABLE IF NOT EXISTS incidents (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id    UUID NOT NULL,
    organization_id UUID NULL,
    project_id      UUID NOT NULL,
    deployment_id   UUID NULL,
    severity        VARCHAR(24) NOT NULL,
    title           VARCHAR(255) NOT NULL,
    detected_at     TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    resolved_at     TIMESTAMPTZ NULL,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_inc_project FOREIGN KEY (project_id) REFERENCES projects (id) ON DELETE CASCADE,
    CONSTRAINT fk_inc_deployment FOREIGN KEY (deployment_id) REFERENCES deployments (id) ON DELETE SET NULL,
    CONSTRAINT chk_inc_severity CHECK (severity IN ('CRITICAL', 'HIGH', 'MEDIUM', 'LOW'))
);

CREATE INDEX IF NOT EXISTS idx_inc_proj_detected ON incidents (project_id, detected_at DESC);
CREATE INDEX IF NOT EXISTS idx_inc_deployment ON incidents (deployment_id);
CREATE INDEX IF NOT EXISTS idx_inc_org ON incidents (organization_id);
