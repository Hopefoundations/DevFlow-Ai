-- =====================================================================
-- V2: API Workspace (collections, folders, requests, environments)
--     and API execution logs (history + monitoring)
-- =====================================================================

CREATE TABLE api_collections (
    id            UUID          PRIMARY KEY,
    workspace_id  UUID          NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    name          VARCHAR(120)  NOT NULL,
    description   VARCHAR(2000),
    created_by    UUID          REFERENCES users (id) ON DELETE SET NULL,
    created_at    TIMESTAMPTZ   NOT NULL,
    updated_at    TIMESTAMPTZ   NOT NULL,
    CONSTRAINT uq_api_collections_name UNIQUE (workspace_id, name)
);
CREATE INDEX ix_api_collections_workspace ON api_collections (workspace_id);

CREATE TABLE api_folders (
    id                UUID          PRIMARY KEY,
    collection_id     UUID          NOT NULL REFERENCES api_collections (id) ON DELETE CASCADE,
    parent_folder_id  UUID          REFERENCES api_folders (id) ON DELETE CASCADE,
    name              VARCHAR(120)  NOT NULL,
    position          INTEGER       NOT NULL DEFAULT 0,
    created_at        TIMESTAMPTZ   NOT NULL,
    updated_at        TIMESTAMPTZ   NOT NULL
);
CREATE INDEX ix_api_folders_collection ON api_folders (collection_id);
CREATE INDEX ix_api_folders_parent ON api_folders (parent_folder_id);

CREATE TABLE api_requests (
    id             UUID          PRIMARY KEY,
    collection_id  UUID          NOT NULL REFERENCES api_collections (id) ON DELETE CASCADE,
    folder_id      UUID          REFERENCES api_folders (id) ON DELETE CASCADE,
    name           VARCHAR(160)  NOT NULL,
    method         VARCHAR(10)   NOT NULL,
    url            VARCHAR(4000) NOT NULL,
    headers        JSONB         NOT NULL DEFAULT '[]'::jsonb,
    query_params   JSONB         NOT NULL DEFAULT '[]'::jsonb,
    body           TEXT,
    body_type      VARCHAR(10)   NOT NULL DEFAULT 'NONE',
    description    VARCHAR(2000),
    position       INTEGER       NOT NULL DEFAULT 0,
    created_at     TIMESTAMPTZ   NOT NULL,
    updated_at     TIMESTAMPTZ   NOT NULL,
    CONSTRAINT ck_api_requests_method CHECK (method IN ('GET', 'POST', 'PUT', 'PATCH', 'DELETE')),
    CONSTRAINT ck_api_requests_body_type CHECK (body_type IN ('NONE', 'JSON', 'TEXT'))
);
CREATE INDEX ix_api_requests_collection ON api_requests (collection_id);
CREATE INDEX ix_api_requests_folder ON api_requests (folder_id);

CREATE TABLE api_environments (
    id            UUID          PRIMARY KEY,
    workspace_id  UUID          NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    name          VARCHAR(120)  NOT NULL,
    -- [{key, value, enabled, secret}] ; values of secret variables are AES-GCM encrypted
    variables     JSONB         NOT NULL DEFAULT '[]'::jsonb,
    created_at    TIMESTAMPTZ   NOT NULL,
    updated_at    TIMESTAMPTZ   NOT NULL,
    CONSTRAINT uq_api_environments_name UNIQUE (workspace_id, name)
);

CREATE TABLE api_execution_logs (
    id                     UUID           PRIMARY KEY,
    workspace_id           UUID           NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    request_id             UUID           REFERENCES api_requests (id) ON DELETE SET NULL,
    executed_by            UUID           REFERENCES users (id) ON DELETE SET NULL,
    method                 VARCHAR(10)    NOT NULL,
    url                    VARCHAR(4000)  NOT NULL,   -- sensitive query params redacted
    host                   VARCHAR(255)   NOT NULL,
    path                   VARCHAR(2000)  NOT NULL,
    request_headers        JSONB          NOT NULL DEFAULT '[]'::jsonb,  -- sensitive values redacted
    request_body           TEXT,
    status_code            INTEGER,
    success                BOOLEAN        NOT NULL,
    error_message          VARCHAR(1000),
    duration_ms            BIGINT         NOT NULL,
    response_size_bytes    BIGINT         NOT NULL DEFAULT 0,
    response_headers       JSONB          NOT NULL DEFAULT '[]'::jsonb,
    response_body_preview  TEXT,
    response_truncated     BOOLEAN        NOT NULL DEFAULT FALSE,
    created_at             TIMESTAMPTZ    NOT NULL,
    updated_at             TIMESTAMPTZ    NOT NULL
);
CREATE INDEX ix_api_logs_workspace_created ON api_execution_logs (workspace_id, created_at DESC);
CREATE INDEX ix_api_logs_workspace_status ON api_execution_logs (workspace_id, status_code);
CREATE INDEX ix_api_logs_workspace_host ON api_execution_logs (workspace_id, host);
CREATE INDEX ix_api_logs_request ON api_execution_logs (request_id);
