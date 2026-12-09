# Configuration

All configuration comes from **environment variables**. For convenience, the backend also reads a `.env`
file in the project root (or in `backend/`) when run locally, and Docker Compose reads the same `.env`.
Start from the template:

```powershell
Copy-Item .env.example .env
```

`.env` is git-ignored. Never commit real values, and never put secrets in `application.yml`.

## Required

| Variable | Description | How to generate |
|----------|-------------|-----------------|
| `POSTGRES_PASSWORD` | Database password (used by both the Postgres container and the backend) | any strong password |
| `DEVFLOW_JWT_SECRET` | HMAC key that signs access tokens. **≥ 32 characters**; the app refuses to start otherwise. Changing it logs everyone out. | `openssl rand -base64 48` |
| `DEVFLOW_ENCRYPTION_KEY` | AES-256 key for stored credentials. **Base64 of exactly 32 bytes**, validated at startup. Changing it makes stored GitHub tokens, AI keys, webhook secrets and secret variables unreadable. | `openssl rand -base64 32` |

## Database

| Variable | Default | Description |
|----------|---------|-------------|
| `POSTGRES_DB` | `devflow` | Database name |
| `POSTGRES_USER` | `devflow` | Database user |
| `POSTGRES_PORT` | `5432` | Host port for the Postgres container (bound to 127.0.0.1) |
| `DB_URL` | `jdbc:postgresql://localhost:5432/devflow` | JDBC URL used when the backend runs on your machine. Docker Compose overrides it to point at the `postgres` service. |

## URLs, cookies and CORS

| Variable | Default | Description |
|----------|---------|-------------|
| `DEVFLOW_FRONTEND_URL` | `http://localhost:5173` | Where users are sent after the GitHub OAuth callback |
| `DEVFLOW_PUBLIC_BASE_URL` | `http://localhost:8080` | Public base used to build webhook receive URLs (`<base>/api/hooks/<id>`) |
| `DEVFLOW_CORS_ALLOWED_ORIGINS` | `http://localhost:5173` | Comma-separated browser origins allowed to call the API cross-origin |
| `DEVFLOW_COOKIE_SECURE` | `false` | Mark the refresh cookie `Secure` (HTTPS only). **Set `true` in production.** |
| `DEVFLOW_TRUST_FORWARDED_HEADERS` | `false` | Use `X-Real-IP` as the client IP for rate limiting. Only safe behind a proxy that overwrites it; Docker Compose sets this to `true` because the backend is reachable only through nginx. |
| `DEVFLOW_DOCKER_PUBLIC_URL` | `http://localhost:3000` | **Docker stack only.** The one public URL of nginx. Compose derives CORS, the frontend URL, the public base URL and the GitHub callback from it, so in Docker you set this instead of the four variables above. |
| `DEVFLOW_BOOTSTRAP_ADMIN_EMAIL` | empty | The account registered with this email receives the global `ROLE_ADMIN` (access to `/api/admin/**`). |

### Local development vs Docker

| | Local dev | Docker |
|---|---|---|
| UI | `http://localhost:5173` (Vite) | `http://localhost:3000` (nginx) |
| API as seen by the browser | `http://localhost:5173/api` → proxied to `:8080` | `http://localhost:3000/api` → proxied to the backend container |
| Webhook receive URLs | `http://localhost:8080/api/hooks/…` | `http://localhost:3000/api/hooks/…` |
| GitHub OAuth callback | `http://localhost:8080/api/github/oauth/callback` | `http://localhost:3000/api/github/oauth/callback` |

The Vite dev server proxies to `http://localhost:8080` by default; set `DEVFLOW_API_URL` before
`npm run dev` to point it elsewhere.

## API Workspace

| Variable | Default | Description |
|----------|---------|-------------|
| `DEVFLOW_HTTP_ALLOW_PRIVATE_NETWORKS` | `false` | **Keep `false`.** `true` disables SSRF protection so requests may reach localhost and private networks. Intended only for automated tests. |

Fixed limits (in `application.yml` under `devflow.http-client`): connect timeout 5 s, default timeout
15 s, max timeout 30 s, max response 1 MiB, max request body 1 MiB.

## Webhooks

Fixed in `application.yml` under `devflow.webhooks`: max payload 256 KiB, signature timestamp tolerance
5 minutes, max processing attempts 5, automatic retries enabled.

## GitHub (optional)

| Variable | Default | Description |
|----------|---------|-------------|
| `GITHUB_CLIENT_ID` | empty | OAuth App client ID |
| `GITHUB_CLIENT_SECRET` | empty | OAuth App client secret |
| `GITHUB_OAUTH_REDIRECT_URI` | `http://localhost:8080/api/github/oauth/callback` | Must exactly match the OAuth App's callback URL. Docker Compose sets it from `DEVFLOW_DOCKER_PUBLIC_URL`. |
| `DEVFLOW_GITHUB_DEMO_MODE` | `false` (template: `true`) | Allows a clearly-labelled DEMO connection with sample data. **Development only.** |

Without OAuth credentials, the OAuth button reports "not configured", but users can still connect with
a **personal access token** (stored encrypted).

### GitHub OAuth App

1. Open <https://github.com/settings/developers> → **OAuth Apps** → **New OAuth App**.
2. **Application name:** `DevFlow AI (local)`.
3. **Homepage URL:** `http://localhost:5173` (or `http://localhost:3000` for Docker).
4. **Authorization callback URL:** `http://localhost:8080/api/github/oauth/callback` for local dev, or
   `http://localhost:3000/api/github/oauth/callback` for Docker. It must match `GITHUB_OAUTH_REDIRECT_URI` exactly.
5. Create the app, then **Generate a new client secret**.
6. Put the Client ID and secret in `.env` as `GITHUB_CLIENT_ID` / `GITHUB_CLIENT_SECRET`, then restart the backend.

DevFlow requests the `repo` and `read:user` scopes (read access to your repositories, including private ones).

### Personal access token instead

Create a fine-grained token at <https://github.com/settings/tokens?type=beta> with **read-only** access to
*Contents*, *Issues*, *Pull requests* and *Metadata* for the repositories you want, then paste it on the
GitHub page in DevFlow (workspace ADMIN required).

## AI provider (optional)

DevFlow works without any AI key: the assistant then uses a built-in rule-based helper and labels every
answer as **not AI**. There are two ways to connect a real provider:

1. **Per workspace (recommended):** a workspace ADMIN opens **Settings → AI provider**, chooses the
   provider and pastes a key. The key is encrypted and never shown again. This takes priority.
2. **Server-wide default:** set the variables below. It's used by every workspace that has no config of its own.

| Variable | Description |
|----------|-------------|
| `DEVFLOW_AI_PROVIDER` | `ANTHROPIC` or `OPENAI_COMPATIBLE`. Empty = no server-wide AI. |
| `DEVFLOW_AI_API_KEY` | The provider API key |
| `DEVFLOW_AI_MODEL` | Model ID. Optional for Anthropic (default `claude-opus-5-5`); required for OpenAI-compatible. |
| `DEVFLOW_AI_BASE_URL` | Required for OpenAI-compatible (for example `https://api.openai.com/v1`); optional for Anthropic. |

Fixed: max output tokens 16 000, request timeout 120 s.

**Getting an Anthropic API key:** create one in the Claude Console (<https://console.anthropic.com>,
*API keys*) and paste it into Settings → AI provider, or put it in `.env` as `DEVFLOW_AI_API_KEY`. Use
**Test connection** on the Settings page to confirm it works.

## Frontend

The frontend has no runtime configuration: it always calls `/api` on its own origin. Build-time only:

| Variable | Where | Description |
|----------|-------|-------------|
| `DEVFLOW_API_URL` | `npm run dev` | Backend address for the Vite proxy (default `http://localhost:8080`) |

## Fixed settings worth knowing

| Setting | Value |
|---------|-------|
| Access token lifetime | 15 minutes |
| Refresh token lifetime | 7 days |
| Database schema | Flyway migrations; Hibernate `validate` only |
| Exposed actuator endpoints | `health`, `info` (no details) |
| Threads | Java virtual threads enabled |
