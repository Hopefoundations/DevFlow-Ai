-- =====================================================================
-- V1: identity, workspaces, projects, tasks, activity
-- =====================================================================

-- ---------- Users & roles ----------
CREATE TABLE roles (
    id          SMALLINT     PRIMARY KEY,
    name        VARCHAR(50)  NOT NULL UNIQUE,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);
INSERT INTO roles (id, name) VALUES (1, 'ROLE_USER'), (2, 'ROLE_ADMIN');

CREATE TABLE users (
    id             UUID          PRIMARY KEY,
    email          VARCHAR(320)  NOT NULL,
    password_hash  VARCHAR(255)  NOT NULL,
    display_name   VARCHAR(100)  NOT NULL,
    enabled        BOOLEAN       NOT NULL DEFAULT TRUE,
    created_at     TIMESTAMPTZ   NOT NULL,
    updated_at     TIMESTAMPTZ   NOT NULL,
    CONSTRAINT uq_users_email UNIQUE (email),
    CONSTRAINT ck_users_email_lowercase CHECK (email = lower(email))
);

CREATE TABLE user_roles (
    user_id  UUID      NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    role_id  SMALLINT  NOT NULL REFERENCES roles (id) ON DELETE RESTRICT,
    PRIMARY KEY (user_id, role_id)
);

CREATE TABLE refresh_tokens (
    id           UUID         PRIMARY KEY,
    user_id      UUID         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    token_hash   VARCHAR(64)  NOT NULL,           -- SHA-256 hex; the raw token is never stored
    family_id    UUID         NOT NULL,           -- all rotations of one login share a family
    expires_at   TIMESTAMPTZ  NOT NULL,
    revoked_at   TIMESTAMPTZ,
    replaced_by  UUID,
    created_at   TIMESTAMPTZ  NOT NULL,
    updated_at   TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uq_refresh_tokens_hash UNIQUE (token_hash)
);
CREATE INDEX ix_refresh_tokens_user ON refresh_tokens (user_id);
CREATE INDEX ix_refresh_tokens_family ON refresh_tokens (family_id);
CREATE INDEX ix_refresh_tokens_expires ON refresh_tokens (expires_at);

-- ---------- Workspaces ----------
CREATE TABLE workspaces (
    id           UUID          PRIMARY KEY,
    name         VARCHAR(100)  NOT NULL,
    description  VARCHAR(1000),
    owner_id     UUID          NOT NULL REFERENCES users (id) ON DELETE RESTRICT,
    created_at   TIMESTAMPTZ   NOT NULL,
    updated_at   TIMESTAMPTZ   NOT NULL
);
CREATE INDEX ix_workspaces_owner ON workspaces (owner_id);

CREATE TABLE workspace_members (
    id            UUID         PRIMARY KEY,
    workspace_id  UUID         NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    user_id       UUID         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    role          VARCHAR(20)  NOT NULL,
    created_at    TIMESTAMPTZ  NOT NULL,
    updated_at    TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uq_workspace_members UNIQUE (workspace_id, user_id),
    CONSTRAINT ck_workspace_members_role CHECK (role IN ('OWNER', 'ADMIN', 'MEMBER', 'VIEWER'))
);
CREATE INDEX ix_workspace_members_user ON workspace_members (user_id);

-- ---------- Projects ----------
CREATE TABLE projects (
    id            UUID          PRIMARY KEY,
    workspace_id  UUID          NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    name          VARCHAR(120)  NOT NULL,
    description   VARCHAR(4000),
    status        VARCHAR(20)   NOT NULL,
    created_by    UUID          REFERENCES users (id) ON DELETE SET NULL,
    created_at    TIMESTAMPTZ   NOT NULL,
    updated_at    TIMESTAMPTZ   NOT NULL,
    CONSTRAINT uq_projects_workspace_name UNIQUE (workspace_id, name),
    CONSTRAINT ck_projects_status CHECK (status IN ('PLANNED', 'ACTIVE', 'ON_HOLD', 'COMPLETED', 'ARCHIVED'))
);
CREATE INDEX ix_projects_workspace ON projects (workspace_id);

CREATE TABLE project_members (
    id          UUID         PRIMARY KEY,
    project_id  UUID         NOT NULL REFERENCES projects (id) ON DELETE CASCADE,
    user_id     UUID         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    role        VARCHAR(20)  NOT NULL,
    created_at  TIMESTAMPTZ  NOT NULL,
    updated_at  TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uq_project_members UNIQUE (project_id, user_id),
    CONSTRAINT ck_project_members_role CHECK (role IN ('LEAD', 'MEMBER'))
);
CREATE INDEX ix_project_members_user ON project_members (user_id);

-- ---------- Tasks ----------
CREATE TABLE tasks (
    id            UUID          PRIMARY KEY,
    workspace_id  UUID          NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    project_id    UUID          NOT NULL REFERENCES projects (id) ON DELETE CASCADE,
    title         VARCHAR(200)  NOT NULL,
    description   TEXT,
    status        VARCHAR(20)   NOT NULL,
    priority      VARCHAR(20)   NOT NULL,
    assignee_id   UUID          REFERENCES users (id) ON DELETE SET NULL,
    reporter_id   UUID          REFERENCES users (id) ON DELETE SET NULL,
    due_date      DATE,
    position      INTEGER       NOT NULL DEFAULT 0,
    created_at    TIMESTAMPTZ   NOT NULL,
    updated_at    TIMESTAMPTZ   NOT NULL,
    CONSTRAINT ck_tasks_status CHECK (status IN ('BACKLOG', 'TODO', 'IN_PROGRESS', 'IN_REVIEW', 'DONE')),
    CONSTRAINT ck_tasks_priority CHECK (priority IN ('LOW', 'MEDIUM', 'HIGH', 'URGENT'))
);
CREATE INDEX ix_tasks_workspace_status ON tasks (workspace_id, status);
CREATE INDEX ix_tasks_project_status ON tasks (project_id, status, position);
CREATE INDEX ix_tasks_assignee ON tasks (assignee_id);

CREATE TABLE task_comments (
    id          UUID         PRIMARY KEY,
    task_id     UUID         NOT NULL REFERENCES tasks (id) ON DELETE CASCADE,
    author_id   UUID         REFERENCES users (id) ON DELETE SET NULL,
    body        TEXT         NOT NULL,
    created_at  TIMESTAMPTZ  NOT NULL,
    updated_at  TIMESTAMPTZ  NOT NULL
);
CREATE INDEX ix_task_comments_task ON task_comments (task_id, created_at);

-- ---------- Activity history ----------
CREATE TABLE activity_logs (
    id            UUID          PRIMARY KEY,
    workspace_id  UUID          NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    project_id    UUID          REFERENCES projects (id) ON DELETE CASCADE,
    actor_id      UUID          REFERENCES users (id) ON DELETE SET NULL,
    action        VARCHAR(100)  NOT NULL,
    entity_type   VARCHAR(50)   NOT NULL,
    entity_id     UUID,
    summary       VARCHAR(500)  NOT NULL,
    created_at    TIMESTAMPTZ   NOT NULL,
    updated_at    TIMESTAMPTZ   NOT NULL
);
CREATE INDEX ix_activity_workspace_created ON activity_logs (workspace_id, created_at DESC);
CREATE INDEX ix_activity_project_created ON activity_logs (project_id, created_at DESC);
