-- V13__notifications_and_outbound_webhooks.sql
-- Unified Notification Hub, user notification preferences, ChatOps & SSRF-protected Outbound Webhooks

CREATE TABLE IF NOT EXISTS notifications (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id    UUID NOT NULL,
    organization_id UUID NULL,
    user_id         UUID NOT NULL,
    category        VARCHAR(64) NOT NULL,
    title           VARCHAR(255) NOT NULL,
    body            TEXT NOT NULL,
    entity_type     VARCHAR(64) NULL,
    entity_id       VARCHAR(128) NULL,
    link_path       TEXT NULL,
    read_at         TIMESTAMPTZ NULL,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_notif_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_notif_user_created ON notifications (user_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_notif_user_unread ON notifications (user_id, read_at);
CREATE INDEX IF NOT EXISTS idx_notif_org ON notifications (organization_id);

CREATE TABLE IF NOT EXISTS notification_preferences (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id     UUID NOT NULL,
    channel     VARCHAR(24) NOT NULL,
    event_type  VARCHAR(64) NOT NULL,
    enabled     BOOLEAN NOT NULL DEFAULT TRUE,
    webhook_url TEXT NULL,
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_np_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT uq_np_user_channel_event UNIQUE (user_id, channel, event_type),
    CONSTRAINT chk_np_channel CHECK (channel IN ('IN_APP', 'EMAIL', 'SLACK', 'TEAMS'))
);

CREATE TABLE IF NOT EXISTS outbound_webhooks (
    id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id     UUID NOT NULL,
    organization_id  UUID NULL,
    url              TEXT NOT NULL,
    secret_encrypted TEXT NOT NULL,
    events_json      TEXT NOT NULL DEFAULT '[]',
    active           BOOLEAN NOT NULL DEFAULT TRUE,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_ow_workspace ON outbound_webhooks (workspace_id);
CREATE INDEX IF NOT EXISTS idx_ow_org ON outbound_webhooks (organization_id);

CREATE TABLE IF NOT EXISTS outbound_webhook_deliveries (
    id           UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    webhook_id   UUID NOT NULL,
    event_type   VARCHAR(64) NOT NULL,
    status_code  INTEGER NULL,
    attempts     INTEGER NOT NULL DEFAULT 1,
    last_error   TEXT NULL,
    delivered_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_owd_webhook FOREIGN KEY (webhook_id) REFERENCES outbound_webhooks (id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_owd_webhook_time ON outbound_webhook_deliveries (webhook_id, delivered_at DESC);
