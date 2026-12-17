-- V12__password_reset_mfa_api_keys_and_sessions.sql
-- Enterprise IAM: password reset tokens, TOTP MFA, scoped API keys, SSO providers, org plan quotas, and session metadata

CREATE TABLE IF NOT EXISTS password_reset_tokens (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id     UUID NOT NULL,
    token_hash  VARCHAR(64) NOT NULL UNIQUE,
    expires_at  TIMESTAMPTZ NOT NULL,
    used_at     TIMESTAMPTZ NULL,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_prt_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_prt_token_hash ON password_reset_tokens (token_hash);
CREATE INDEX IF NOT EXISTS idx_prt_user_id ON password_reset_tokens (user_id);

CREATE TABLE IF NOT EXISTS user_mfa_settings (
    user_id                    UUID PRIMARY KEY,
    totp_secret_encrypted      TEXT NOT NULL,
    enabled                    BOOLEAN NOT NULL DEFAULT FALSE,
    recovery_codes_hashes_json TEXT NOT NULL DEFAULT '[]',
    enabled_at                 TIMESTAMPTZ NULL,
    updated_at                 TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_ums_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS api_keys (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id    UUID NOT NULL,
    organization_id UUID NULL,
    user_id         UUID NOT NULL,
    name            VARCHAR(120) NOT NULL,
    key_prefix      VARCHAR(32) NOT NULL,
    key_hash        VARCHAR(64) NOT NULL UNIQUE,
    scopes_json     TEXT NOT NULL DEFAULT '[]',
    last_used_at    TIMESTAMPTZ NULL,
    expires_at      TIMESTAMPTZ NULL,
    revoked_at      TIMESTAMPTZ NULL,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_ak_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_ak_key_hash ON api_keys (key_hash);
CREATE INDEX IF NOT EXISTS idx_ak_user_id ON api_keys (user_id);
CREATE INDEX IF NOT EXISTS idx_ak_workspace_id ON api_keys (workspace_id);
CREATE INDEX IF NOT EXISTS idx_ak_org_id ON api_keys (organization_id);

CREATE TABLE IF NOT EXISTS org_sso_providers (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id         UUID NOT NULL,
    provider_type           VARCHAR(16) NOT NULL,
    issuer_url              TEXT NULL,
    client_id               VARCHAR(255) NULL,
    client_secret_encrypted TEXT NULL,
    metadata_xml            TEXT NULL,
    domain_hint             VARCHAR(255) NULL,
    enabled                 BOOLEAN NOT NULL DEFAULT FALSE,
    created_at              TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at              TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_osp_org FOREIGN KEY (organization_id) REFERENCES organizations (id) ON DELETE CASCADE,
    CONSTRAINT chk_osp_provider_type CHECK (provider_type IN ('OIDC', 'SAML'))
);

CREATE INDEX IF NOT EXISTS idx_osp_org_id ON org_sso_providers (organization_id);
CREATE INDEX IF NOT EXISTS idx_osp_domain_hint ON org_sso_providers (domain_hint);

CREATE TABLE IF NOT EXISTS org_plan_quotas (
    organization_id     UUID PRIMARY KEY,
    plan_tier           VARCHAR(24) NOT NULL DEFAULT 'FREE',
    ai_rpm_limit        INTEGER NOT NULL DEFAULT 60,
    ai_daily_token_limit BIGINT NOT NULL DEFAULT 100000,
    gateway_rpm_limit   INTEGER NOT NULL DEFAULT 300,
    updated_at          TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_opq_org FOREIGN KEY (organization_id) REFERENCES organizations (id) ON DELETE CASCADE,
    CONSTRAINT chk_opq_plan_tier CHECK (plan_tier IN ('FREE', 'PRO', 'ENTERPRISE'))
);

ALTER TABLE sessions ADD COLUMN IF NOT EXISTS device_info VARCHAR(255);
ALTER TABLE sessions ADD COLUMN IF NOT EXISTS ip_address VARCHAR(64);
ALTER TABLE sessions ADD COLUMN IF NOT EXISTS last_active_at TIMESTAMPTZ;
