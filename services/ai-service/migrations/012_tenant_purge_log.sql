-- Phase 5: Tenant Offboarding / GDPR Erasure idempotency tracking table
CREATE TABLE IF NOT EXISTS tenant_purge_log (
    organization_id UUID PRIMARY KEY,
    actor_user_id UUID NULL,
    correlation_id VARCHAR(128) NULL,
    purged_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    details_json JSONB DEFAULT '{}'::jsonb
);
