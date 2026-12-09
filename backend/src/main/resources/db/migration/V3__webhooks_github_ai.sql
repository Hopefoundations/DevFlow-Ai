-- =====================================================================
-- V3: inbound webhooks, GitHub integration, AI provider configuration
-- =====================================================================

-- ---------- Webhooks (inbound; `direction` column keeps room for outbound later) ----------
CREATE TABLE webhook_endpoints (
    id                UUID          PRIMARY KEY,
    workspace_id      UUID          NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    name              VARCHAR(120)  NOT NULL,
    description       VARCHAR(1000),
    direction         VARCHAR(10)   NOT NULL DEFAULT 'INBOUND',
    public_id         VARCHAR(64)   NOT NULL,     -- unguessable id used in the receive URL
    encrypted_secret  TEXT          NOT NULL,     -- AES-GCM encrypted signing secret
    signature_scheme  VARCHAR(30)   NOT NULL,
    enabled           BOOLEAN       NOT NULL DEFAULT TRUE,
    last_received_at  TIMESTAMPTZ,
    created_by        UUID          REFERENCES users (id) ON DELETE SET NULL,
    created_at        TIMESTAMPTZ   NOT NULL,
    updated_at        TIMESTAMPTZ   NOT NULL,
    CONSTRAINT uq_webhook_endpoints_public_id UNIQUE (public_id),
    CONSTRAINT uq_webhook_endpoints_name UNIQUE (workspace_id, name),
    CONSTRAINT ck_webhook_endpoints_direction CHECK (direction IN ('INBOUND')),
    CONSTRAINT ck_webhook_endpoints_scheme CHECK (signature_scheme IN ('DEVFLOW_HMAC_SHA256', 'GITHUB_HMAC_SHA256'))
);
CREATE INDEX ix_webhook_endpoints_workspace ON webhook_endpoints (workspace_id);

CREATE TABLE webhook_events (
    id                 UUID          PRIMARY KEY,
    endpoint_id        UUID          NOT NULL REFERENCES webhook_endpoints (id) ON DELETE CASCADE,
    workspace_id       UUID          NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    idempotency_key    VARCHAR(255),
    event_type         VARCHAR(255),
    status             VARCHAR(20)   NOT NULL,
    signature_valid    BOOLEAN       NOT NULL,
    headers            JSONB         NOT NULL DEFAULT '[]'::jsonb,
    payload            TEXT,
    payload_size       INTEGER       NOT NULL DEFAULT 0,
    attempts           INTEGER       NOT NULL DEFAULT 0,
    duplicate_count    INTEGER       NOT NULL DEFAULT 0,
    last_error         VARCHAR(1000),
    next_retry_at      TIMESTAMPTZ,
    processed_at       TIMESTAMPTZ,
    source_ip          VARCHAR(64),
    received_at        TIMESTAMPTZ   NOT NULL,
    created_at         TIMESTAMPTZ   NOT NULL,
    updated_at         TIMESTAMPTZ   NOT NULL,
    CONSTRAINT ck_webhook_events_status CHECK (status IN ('RECEIVED', 'PROCESSING', 'PROCESSED', 'FAILED', 'REJECTED'))
);
-- Idempotency: one accepted event per (endpoint, key). Rejected deliveries have no key.
CREATE UNIQUE INDEX uq_webhook_events_idempotency
    ON webhook_events (endpoint_id, idempotency_key) WHERE idempotency_key IS NOT NULL;
CREATE INDEX ix_webhook_events_workspace_received ON webhook_events (workspace_id, received_at DESC);
CREATE INDEX ix_webhook_events_endpoint_received ON webhook_events (endpoint_id, received_at DESC);
CREATE INDEX ix_webhook_events_retry ON webhook_events (status, next_retry_at);

-- ---------- GitHub ----------
CREATE TABLE github_connections (
    id                      UUID          PRIMARY KEY,
    workspace_id            UUID          NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    connection_type         VARCHAR(20)   NOT NULL,
    github_login            VARCHAR(100)  NOT NULL,
    github_user_id          BIGINT,
    encrypted_access_token  TEXT,          -- AES-GCM encrypted; NULL only for DEMO connections
    scopes                  VARCHAR(500),
    status                  VARCHAR(20)   NOT NULL,
    last_error              VARCHAR(1000),
    connected_by            UUID          REFERENCES users (id) ON DELETE SET NULL,
    created_at              TIMESTAMPTZ   NOT NULL,
    updated_at              TIMESTAMPTZ   NOT NULL,
    CONSTRAINT uq_github_connections_workspace UNIQUE (workspace_id),
    CONSTRAINT ck_github_connections_type CHECK (connection_type IN ('OAUTH', 'PERSONAL_TOKEN', 'DEMO')),
    CONSTRAINT ck_github_connections_status CHECK (status IN ('ACTIVE', 'ERROR')),
    CONSTRAINT ck_github_connections_token CHECK (connection_type = 'DEMO' OR encrypted_access_token IS NOT NULL)
);

CREATE TABLE github_repositories (
    id              UUID           PRIMARY KEY,
    workspace_id    UUID           NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    connection_id   UUID           NOT NULL REFERENCES github_connections (id) ON DELETE CASCADE,
    github_repo_id  BIGINT         NOT NULL,
    full_name       VARCHAR(255)   NOT NULL,
    description     VARCHAR(1000),
    private_repo    BOOLEAN        NOT NULL,
    default_branch  VARCHAR(255),
    html_url        VARCHAR(500)   NOT NULL,
    language        VARCHAR(100),
    stars           INTEGER        NOT NULL DEFAULT 0,
    created_at      TIMESTAMPTZ    NOT NULL,
    updated_at      TIMESTAMPTZ    NOT NULL,
    CONSTRAINT uq_github_repositories UNIQUE (workspace_id, github_repo_id)
);
CREATE INDEX ix_github_repositories_connection ON github_repositories (connection_id);

CREATE TABLE task_github_links (
    id                    UUID          PRIMARY KEY,
    task_id               UUID          NOT NULL REFERENCES tasks (id) ON DELETE CASCADE,
    repository_id         UUID          REFERENCES github_repositories (id) ON DELETE SET NULL,
    repository_full_name  VARCHAR(255)  NOT NULL,
    link_type             VARCHAR(20)   NOT NULL,
    number                INTEGER       NOT NULL,
    title                 VARCHAR(500)  NOT NULL,
    url                   VARCHAR(500)  NOT NULL,
    state                 VARCHAR(20),
    created_at            TIMESTAMPTZ   NOT NULL,
    updated_at            TIMESTAMPTZ   NOT NULL,
    CONSTRAINT uq_task_github_links UNIQUE (task_id, repository_full_name, link_type, number),
    CONSTRAINT ck_task_github_links_type CHECK (link_type IN ('ISSUE', 'PULL_REQUEST'))
);
CREATE INDEX ix_task_github_links_task ON task_github_links (task_id);

-- ---------- AI provider configuration (one per workspace) ----------
CREATE TABLE ai_provider_configs (
    id                 UUID          PRIMARY KEY,
    workspace_id       UUID          NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    provider           VARCHAR(30)   NOT NULL,
    model              VARCHAR(120)  NOT NULL,
    base_url           VARCHAR(500),
    encrypted_api_key  TEXT          NOT NULL,   -- AES-GCM encrypted; never returned by the API
    enabled            BOOLEAN       NOT NULL DEFAULT TRUE,
    updated_by         UUID          REFERENCES users (id) ON DELETE SET NULL,
    created_at         TIMESTAMPTZ   NOT NULL,
    updated_at         TIMESTAMPTZ   NOT NULL,
    CONSTRAINT uq_ai_provider_configs_workspace UNIQUE (workspace_id),
    CONSTRAINT ck_ai_provider_configs_provider CHECK (provider IN ('ANTHROPIC', 'OPENAI_COMPATIBLE'))
);
