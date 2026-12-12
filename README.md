# DevFlow AI

An AI-powered developer workspace that puts project tasks, an API testing client, API monitoring,
inbound webhooks, GitHub and an AI debugging assistant in one app.

| Area | What you can do |
|------|-----------------|
| **Workspaces & projects** | Create team workspaces, invite members with roles (Owner, Admin, Member, Viewer), group work into projects |
| **Tasks** | Kanban board with drag-and-drop, priorities, due dates, assignees, comments, links to GitHub PRs/issues |
| **API Workspace** | Postman-style collections, folders, saved requests, environments with encrypted secret variables, `{{variable}}` substitution, import/export |
| **Monitoring** | Every API call is logged (with secrets redacted): searchable history, success rate, latency and status-code charts |
| **Webhooks** | Signed inbound endpoints (HMAC-SHA256 or GitHub's scheme), replay protection, idempotency, automatic retries |
| **GitHub** | Connect via OAuth or a personal access token; browse repos, branches, commits, PRs, issues |
| **AI assistant** | Explain HTTP errors, stack traces and logs, analyse a logged API call, generate requests. Works with Anthropic or any OpenAI-compatible API, and has a clearly-labelled rule-based fallback when no AI is configured |
| **Dashboard** | Real numbers from all of the above |

**Stack:** Java 21 · Spring Boot 3.5 · PostgreSQL 17 · Flyway · JWT · React 19 · TypeScript · Vite ·
Tailwind CSS 4 · TanStack Query · Docker Compose.

Project progress and test results: [PROJECT_STATUS.md](PROJECT_STATUS.md).

---

## Prerequisites

| Tool | Needed for | Check |
|------|------------|-------|
| Docker Desktop | database, integration tests, full stack | `docker --version` |
| Java 21 (JDK) | running the backend locally | `java -version` |
| Node.js 20+ | running the frontend locally | `node --version` |

Maven is **not** required: the backend ships with the Maven wrapper (`mvnw` / `mvnw.cmd`).

## 1. Create your `.env`

```powershell
Copy-Item .env.example .env      # macOS/Linux: cp .env.example .env
```

Then open `.env` and replace the two **required** secrets:

```powershell
# Generate values (any of these works):
openssl rand -base64 48   # -> DEVFLOW_JWT_SECRET
openssl rand -base64 32   # -> DEVFLOW_ENCRYPTION_KEY (must be exactly 32 bytes, base64)
```

No OpenSSL? In PowerShell:
`[Convert]::ToBase64String((1..32 | ForEach-Object { Get-Random -Max 256 }) -as [byte[]])`

Also change `POSTGRES_PASSWORD`. `.env` is git-ignored, so never commit it. Every variable is
explained in [docs/CONFIGURATION.md](docs/CONFIGURATION.md).

> **Keep `DEVFLOW_ENCRYPTION_KEY` safe and stable.** It encrypts stored GitHub tokens, AI keys,
> webhook secrets and secret environment variables. If you change it, those values can no longer be
> decrypted and must be entered again.

## 2a. Run everything in Docker (simplest)

```powershell
docker compose up -d --build
```

Open **http://localhost:3000** and register an account. The first workspace is created for you.

- nginx (port 3000) serves the UI and forwards `/api/*` to the backend. The backend has no
  published port at all; nginx and Postgres (`POSTGRES_PORT`, for local database tools) listen on
  `127.0.0.1` only, so other machines on your network cannot reach them.
- Stop: `docker compose down`. Stop and **delete all data**: `docker compose down -v`.
- Logs: `docker compose logs -f backend`.

## 2b. Run for development (hot reload)

Three terminals from the project root:

```powershell
# 1) Database only
docker compose up -d postgres

# 2) Backend on http://localhost:8080 (reads ../.env automatically)
cd backend
.\mvnw.cmd spring-boot:run          # macOS/Linux: ./mvnw spring-boot:run

# 3) Frontend on http://localhost:5173 (proxies /api to :8080)
cd frontend
npm install
npm run dev
```

Open **http://localhost:5173**.

## Tests

```powershell
cd backend
.\mvnw.cmd test       # unit tests only (no Docker needed)
.\mvnw.cmd verify     # unit + integration tests (Testcontainers starts PostgreSQL in Docker)

cd ..\frontend
npm test              # Vitest component and client tests
npm run typecheck     # TypeScript check
npm run build         # production build

# Browser end-to-end tests (Playwright). Needs the app running, e.g. `docker compose up -d --build`.
npx playwright install chromium firefox   # once, downloads the test browsers
npm run e2e                                # desktop Chrome, desktop Firefox and a phone-sized Chrome
npm run e2e -- --project=chromium          # just one of them
$env:E2E_BASE_URL = 'http://localhost:5173'; npm run e2e   # or against the dev server
```

Integration tests are skipped, not failed, if Docker is not running. The end-to-end run also saves a
screenshot of every page in light and dark mode, per browser, to `frontend/e2e-screenshots/` for a quick
visual review. Its GitHub tests use sample data and are skipped unless the server runs with
`DEVFLOW_GITHUB_DEMO_MODE=true`; no real GitHub account is needed.

**Continuous integration.** On GitHub, [.github/workflows/ci.yml](.github/workflows/ci.yml) runs all of the
above on every push to `main` and every pull request: backend tests, frontend checks, then the Playwright
suite against the full Docker stack (started with freshly generated throwaway secrets). Screenshots and
failure traces are attached to each run as the `e2e-results` artifact.

## Optional integrations

- **GitHub.** Create an OAuth App (steps in [docs/CONFIGURATION.md](docs/CONFIGURATION.md#github-oauth-app)),
  or paste a fine-grained personal access token in the GitHub page. Without either, set
  `DEVFLOW_GITHUB_DEMO_MODE=true` (development only) to try the UI with clearly-labelled sample data.
- **AI.** Either set `DEVFLOW_AI_PROVIDER` / `DEVFLOW_AI_API_KEY` in `.env` for the whole server, or
  let a workspace admin add a key in **Settings → AI provider** (stored encrypted). For Anthropic the
  default model is `claude-opus-5-5`. With no provider the assistant still works, using a
  rule-based helper that is always labelled as **not AI**.

## Documentation

| Document | Contents |
|----------|----------|
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | How the pieces fit together, module layout, key design decisions |
| [docs/DATABASE.md](docs/DATABASE.md) | Tables, relationships, migrations |
| [docs/API_DOCUMENTATION.md](docs/API_DOCUMENTATION.md) | Every REST endpoint, roles, error format, webhook signing |
| [docs/SECURITY.md](docs/SECURITY.md) | Threat model and the controls that address it |
| [docs/CONFIGURATION.md](docs/CONFIGURATION.md) | All environment variables, GitHub and AI setup |

## Project layout

```
devflow-ai/
├── backend/            Spring Boot API (Java 21)
│   └── src/main/resources/db/migration/   Flyway SQL migrations
├── frontend/           React + TypeScript single-page app, nginx config for Docker
├── docs/               Architecture, database, API, security, configuration
├── docker-compose.yml  PostgreSQL + backend + frontend
└── .env.example        Configuration template (placeholders only)
```
