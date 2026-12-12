# API Documentation

Base URL: `/api`, i.e. `http://localhost:5173/api` in development (Vite proxy), `http://localhost:3000/api`
with Docker, or `http://localhost:8080/api` when calling the backend directly in development.

All request and response bodies are JSON. Timestamps are ISO-8601 UTC (`2026-12-09T10:15:30Z`),
dates are `YYYY-MM-DD`, IDs are UUIDs.

## Authentication

1. `POST /api/auth/login` (or `/register`) returns an **access token** in the body and sets the
   **refresh token** as an HttpOnly cookie `devflow_refresh` (path `/api/auth`, `SameSite=Strict`).
2. Send the access token on every other call: `Authorization: Bearer <accessToken>`. It expires after
   **15 minutes** (`expiresIn` is in seconds).
3. When it expires, call `POST /api/auth/refresh` with the cookie. You get a new access token and a new
   cookie. Each refresh token works **once**; presenting an already-used one revokes that login everywhere.

```http
POST /api/auth/login
Content-Type: application/json

{ "email": "ada@example.com", "password": "Passw0rd!" }
```

```json
{
  "accessToken": "eyJhbGciOi…",
  "tokenType": "Bearer",
  "expiresIn": 900,
  "user": { "id": "…", "email": "ada@example.com", "displayName": "Ada", "roles": ["ROLE_USER"], "createdAt": "…" }
}
```

## Errors

Every error uses one shape:

```json
{
  "timestamp": "2026-12-09T10:15:30Z",
  "status": 400,
  "code": "VALIDATION_FAILED",
  "message": "Request validation failed",
  "path": "/api/workspaces",
  "fieldErrors": { "name": "must not be blank" }
}
```

| Status | Typical `code` | Meaning |
|--------|----------------|---------|
| 400 | `VALIDATION_FAILED`, `BAD_REQUEST`, `BLOCKED_DESTINATION` | Invalid input; `BLOCKED_DESTINATION` = SSRF protection refused the URL |
| 401 | `UNAUTHORIZED` | Missing/expired token or wrong email/password |
| 403 | `FORBIDDEN` | You are a member but your role is too low |
| 404 | `NOT_FOUND` | Doesn't exist **or** you are not a member of that workspace (deliberately indistinguishable) |
| 409 | `CONFLICT`, `NOT_CONFIGURED` | Duplicate name, or an integration (GitHub OAuth, AI) isn't configured |
| 422 | `AI_REFUSAL` | The AI provider declined the request |
| 429 | `RATE_LIMITED`, `AI_RATE_LIMIT` | Too many requests; see `Retry-After` |
| 502 | `UPSTREAM_ERROR`, `GITHUB_TOKEN_INVALID`, other `AI_*` | GitHub or the AI provider failed |
| 500 | `INTERNAL_ERROR` | Unexpected; details are only in server logs |

## Paging

List endpoints that can grow large return:

```json
{ "items": [ … ], "page": 0, "size": 25, "totalItems": 132, "totalPages": 6 }
```

Query parameters: `page` (0-based), `size`.

## Roles

Workspace roles, lowest to highest: **VIEWER < MEMBER < ADMIN < OWNER**. The "Role" column below is the
minimum role required. Roughly: viewers read, members create and edit content, admins manage settings,
members and integrations, and only the owner can delete the workspace.

---

## Endpoints

### Auth and user (`/api/auth`, `/api/users`)

| Method | Path | Role | Notes |
|--------|------|------|-------|
| POST | `/api/auth/register` | public | `{email, password, displayName}`. Password 8–128 chars with a letter and a digit. Creates a personal workspace. Rate limit 10/min/IP (shared with login). |
| POST | `/api/auth/login` | public | `{email, password}` |
| POST | `/api/auth/refresh` | cookie | Rotates the refresh cookie. 30/min/IP. |
| POST | `/api/auth/logout` | cookie | Revokes the refresh token and clears the cookie. |
| GET | `/api/users/me` | user | Current user |
| PATCH | `/api/users/me` | user | `{displayName}` |
| PUT | `/api/users/me/password` | user | `{currentPassword, newPassword}`. Signs out all sessions. |
| GET | `/api/admin/users` | global `ADMIN` | List of all users (grant via `DEVFLOW_BOOTSTRAP_ADMIN_EMAIL`) |

### Workspaces (`/api/workspaces`)

| Method | Path | Role | Notes |
|--------|------|------|-------|
| GET | `/api/workspaces` | user | Workspaces you belong to, with `myRole` |
| POST | `/api/workspaces` | user | `{name, description?}`. You become OWNER. |
| GET | `/{wid}` | VIEWER | |
| PATCH | `/{wid}` | ADMIN | `{name?, description?}` |
| DELETE | `/{wid}` | OWNER | Deletes all workspace data |
| GET | `/{wid}/members` | VIEWER | |
| POST | `/{wid}/members` | ADMIN | `{email, role}`: the user must already have an account; role cannot be OWNER |
| PATCH | `/{wid}/members/{memberId}` | ADMIN | `{role}`: the owner's role cannot be changed |
| DELETE | `/{wid}/members/{memberId}` | ADMIN (or yourself, to leave) | The owner cannot be removed |
| GET | `/{wid}/activity` | VIEWER | Paged activity feed |
| GET | `/{wid}/dashboard` | VIEWER | Aggregates: members, projects, task stats (by status, overdue, assigned to me), API stats for 7 days, webhooks, GitHub, AI status, recent activity |

### Projects (`/api/workspaces/{wid}/projects`)

| Method | Path | Role | Notes |
|--------|------|------|-------|
| GET | `` | VIEWER | Includes task counts per status |
| POST | `` | MEMBER | `{name, description?, status?}`. Status: `PLANNED, ACTIVE, ON_HOLD, COMPLETED, ARCHIVED` |
| GET / PATCH | `/{pid}` | VIEWER / MEMBER | |
| DELETE | `/{pid}` | ADMIN | Deletes its tasks |
| GET / POST | `/{pid}/members` | VIEWER / MEMBER | `{userId, role: LEAD|MEMBER}` |
| DELETE | `/{pid}/members/{memberId}` | MEMBER | |
| GET | `/{pid}/activity` | VIEWER | |

### Tasks (`/api/workspaces/{wid}/tasks`)

| Method | Path | Role | Notes |
|--------|------|------|-------|
| GET | `` | VIEWER | Filters: `projectId, status, priority, assigneeId, unassigned, q`. Returns an array ordered by status then position. |
| POST | `` | MEMBER | `{projectId, title, description?, status?, priority?, assigneeId?, dueDate?}` |
| GET | `/{tid}` | VIEWER | Includes GitHub links |
| PATCH | `/{tid}` | MEMBER | Any field; `clearAssignee: true` / `clearDueDate: true` to unset |
| PATCH | `/{tid}/move` | MEMBER | `{status, position}`: Kanban drag-and-drop; other cards are renumbered |
| DELETE | `/{tid}` | MEMBER | |
| GET / POST | `/{tid}/comments` | VIEWER / MEMBER | `{body}` |
| DELETE | `/{tid}/comments/{cid}` | author or ADMIN | |
| POST | `/{tid}/github-links` | MEMBER | `{repositoryId, type: ISSUE|PULL_REQUEST, number}`, checked against GitHub |
| DELETE | `/{tid}/github-links/{linkId}` | MEMBER | |

Status values: `BACKLOG, TODO, IN_PROGRESS, IN_REVIEW, DONE`. Priority: `LOW, MEDIUM, HIGH, URGENT`.

### API Workspace

Collections: `/api/workspaces/{wid}/api-collections`

| Method | Path | Role | Notes |
|--------|------|------|-------|
| GET / POST | `` | VIEWER / MEMBER | `{name, description?}` |
| POST | `/import` | MEMBER | Body: a DevFlow export document |
| GET / PUT / DELETE | `/{cid}` | VIEWER / MEMBER / MEMBER | GET returns the full tree (folders + requests) |
| GET | `/{cid}/export` | VIEWER | Download as JSON. Environments (where secrets belong) are not part of an export, but a value typed directly into a request header is exported as-is, so use `{{variables}}` for credentials. |
| POST | `/{cid}/folders` | MEMBER | `{name, parentFolderId?}` |
| PATCH / DELETE | `/{cid}/folders/{fid}` | MEMBER | `{name?, parentFolderId?, moveToRoot?}` |
| POST | `/{cid}/requests` | MEMBER | See *saved request* below |
| GET / PUT / DELETE | `/{cid}/requests/{rid}` | VIEWER / MEMBER / MEMBER | |

Saved request:

```json
{
  "name": "Get user",
  "method": "GET",
  "url": "{{baseUrl}}/users/{{userId}}",
  "headers": [{ "key": "Authorization", "value": "Bearer {{token}}", "enabled": true }],
  "queryParams": [],
  "body": null,
  "bodyType": "NONE",
  "description": null,
  "folderId": null
}
```

Environments: `/api/workspaces/{wid}/api-environments`, GET (VIEWER), POST / PUT `/{eid}` / DELETE `/{eid}` (MEMBER).

```json
{ "name": "Staging", "variables": [
  { "key": "baseUrl", "value": "https://staging.example.com", "enabled": true, "secret": false },
  { "key": "token",   "value": "s3cr3t", "enabled": true, "secret": true }
] }
```

Secret values are encrypted at rest and **never returned**: responses show `"value": null, "hasValue": true`.
To keep an existing secret when updating, send the variable with `"value": null`.

**Execute:** `POST /api/workspaces/{wid}/api-execute` (MEMBER, 60/min per user)

```json
{
  "method": "POST",
  "url": "{{baseUrl}}/orders",
  "headers": [{ "key": "Content-Type", "value": "application/json" }],
  "queryParams": [],
  "body": "{\"sku\":\"A1\"}",
  "bodyType": "JSON",
  "environmentId": "…",
  "requestId": "…",
  "timeoutMs": 10000
}
```

`timeoutMs` defaults to 15 s and is capped at 30 s. The response includes `logId, statusCode, statusText,
success, durationMs, sizeBytes, headers, body` (max 1 MiB, `truncated` flag), `finalUrl` (after
redirects), `unresolvedVariables` and `errorMessage` (timeouts, DNS failures, blocked destinations).
`statusCode` is `null` if no HTTP response was received.

`unresolvedVariables` lists undefined `{{variables}}` in parameters, headers and the body; the request is still
sent. An undefined variable in the **URL** is refused with `400`, and the message names every missing variable.

### Monitoring (`/api/workspaces/{wid}/monitoring`, VIEWER)

| Method | Path | Notes |
|--------|------|-------|
| GET | `/logs` | Paged. Filters: `statusCode`, `statusClass` (`2xx`, `3xx`, `4xx`, `5xx`, or `error` = no response), `success`, `method`, `host`, `q` (URL contains), `requestId`, `from`, `to` (ISO instants) |
| GET | `/logs/{logId}` | Full detail with redacted request headers and the response preview |
| GET | `/metrics?days=7` | `total, successes, failures, successRate, avgDurationMs, p95DurationMs`, `daily` points, `statusCodes` distribution (calls without a response are excluded), `topEndpoints` |

### Webhooks

Management: `/api/workspaces/{wid}`

| Method | Path | Role | Notes |
|--------|------|------|-------|
| GET | `/webhooks` | VIEWER | Endpoints with event counts |
| POST | `/webhooks` | ADMIN | `{name, description?, signatureScheme?: DEVFLOW_HMAC_SHA256 | GITHUB_HMAC_SHA256}`. The response contains the **signing secret once**. |
| PATCH | `/webhooks/{eid}` | ADMIN | `{name?, description?, enabled?}` |
| POST | `/webhooks/{eid}/rotate-secret` | ADMIN | Returns the new secret once |
| POST | `/webhooks/{eid}/test` | MEMBER | Sends a correctly signed test event through the real pipeline |
| DELETE | `/webhooks/{eid}` | ADMIN | |
| GET | `/webhook-events` | VIEWER | Paged; filters `endpointId`, `status` |
| GET | `/webhook-events/{id}` | VIEWER | Headers (allow-listed) and payload |
| POST | `/webhook-events/{id}/retry` | MEMBER | Re-run processing of a FAILED event |

**Receiving:** `POST /api/hooks/{publicId}`, public with no login. Trust comes from the signature.
The exact URL is the endpoint's `receiveUrl`.

| Response | When |
|----------|------|
| `202 {"status":"PROCESSED","eventId":…}` | Accepted (status may also be `FAILED`, and it will be retried) |
| `200 {"status":"duplicate","eventId":…}` | Same idempotency key seen before; nothing re-processed |
| `401 {"error":"invalid_signature","message":…}` | Bad/missing signature or stale timestamp (the attempt is still logged) |
| `404` | Unknown or disabled endpoint |
| `413` | Payload over 256 KiB |
| `429` | More than 120 requests/min from one IP |

**DevFlow signature scheme** (`DEVFLOW_HMAC_SHA256`):

```
X-DevFlow-Timestamp: <unix seconds>
X-DevFlow-Signature: v1=<hex( HMAC-SHA256( secret, "<timestamp>.<raw body>" ) )>
```

The timestamp must be within ±5 minutes, which blocks replays. Several comma-separated signatures are
accepted, which helps during secret rotation. Example in bash:

```bash
ts=$(date +%s); body='{"event":"order.created","id":"ord_1"}'
sig=$(printf '%s.%s' "$ts" "$body" | openssl dgst -sha256 -hmac "$SECRET" -hex | sed 's/^.* //')
curl -X POST "$RECEIVE_URL" -H "Content-Type: application/json" \
  -H "X-DevFlow-Timestamp: $ts" -H "X-DevFlow-Signature: v1=$sig" -d "$body"
```

**GitHub scheme** (`GITHUB_HMAC_SHA256`): verifies GitHub's `X-Hub-Signature-256: sha256=<hex>` header,
so a GitHub repository webhook can point straight at DevFlow (content type `application/json`).

**Idempotency key**, first present of: `Idempotency-Key`, `X-Idempotency-Key`, `X-DevFlow-Event-Id`,
`X-GitHub-Delivery`, `X-Request-Id`; otherwise the SHA-256 of the body.
**Event type**, first present of: `X-GitHub-Event`, `X-DevFlow-Event`, `X-Event-Type`.
**Retries:** failed processing is retried after 1, 2, 4, 8… minutes, up to 5 attempts.

### GitHub

| Method | Path | Role | Notes |
|--------|------|------|-------|
| GET | `/api/github/config` | user | `{oauthConfigured, demoModeEnabled, callbackUrl}` |
| GET | `/api/github/oauth/callback` | public | GitHub redirects here; then redirects to the UI with `?status=connected` or `?status=error` |
| GET | `/api/workspaces/{wid}/github/connection` | VIEWER | `{connected: false}` when not connected; never contains the token |
| DELETE | `…/github/connection` | ADMIN | Deletes the stored token |
| POST | `…/github/oauth/start` | ADMIN | Returns `{authorizeUrl}`; `409 NOT_CONFIGURED` without an OAuth App |
| POST | `…/github/connect-token` | ADMIN | `{token}`: a personal access token, validated against GitHub, then encrypted |
| POST | `…/github/connect-demo` | ADMIN | Only when `DEVFLOW_GITHUB_DEMO_MODE=true`; data is labelled DEMO |
| GET | `…/github/available-repositories` | MEMBER | Repositories the token can see |
| GET / POST | `…/github/repositories` | VIEWER / ADMIN | Tracked repositories; POST `{fullName: "owner/repo"}` |
| DELETE | `…/github/repositories/{rid}` | ADMIN | |
| GET | `…/github/repositories/{rid}/branches` | VIEWER | |
| GET | `…/github/repositories/{rid}/commits?branch=` | VIEWER | |
| GET | `…/github/repositories/{rid}/pulls?state=open|closed|all` | VIEWER | |
| GET | `…/github/repositories/{rid}/issues?state=` | VIEWER | Pull requests excluded |

### AI assistant (`/api/workspaces/{wid}/ai`)

| Method | Path | Role | Notes |
|--------|------|------|-------|
| GET | `/status` | VIEWER | `{configured, source: WORKSPACE|ENVIRONMENT|NONE, provider, model, canConfigure}` |
| GET | `/config` | ADMIN | `204` when none. The API key is never returned (`hasApiKey: true`). |
| PUT | `/config` | ADMIN | `{provider: ANTHROPIC|OPENAI_COMPATIBLE, model?, baseUrl?, apiKey?, enabled?}`. `apiKey` is required when creating; omit it to keep the stored one. OpenAI-compatible needs `model` and an `https` `baseUrl` (SSRF-checked). |
| DELETE | `/config` | ADMIN | Falls back to the server-wide provider, if any |
| POST | `/config/test` | ADMIN | Sends a tiny request to the provider. 5/min. |
| POST | `/chat` | MEMBER | See below. 20/min per user. |
| POST | `/analyze-execution/{logId}` | MEMBER | `{question?}`: explains a logged API call |

```json
{
  "mode": "STACK_TRACE",
  "message": "Why does this fail?",
  "context": "java.lang.NullPointerException at com.example.OrderService.total(OrderService.java:42) …",
  "history": [{ "role": "user", "content": "…" }, { "role": "assistant", "content": "…" }]
}
```

Modes: `GENERAL, HTTP_ERROR, API_ANALYSIS, STACK_TRACE, LOG_SUMMARY, DOCS_EXPLAIN, GENERATE_REQUEST`.

```json
{
  "source": "AI",
  "provider": "ANTHROPIC",
  "model": "claude-opus-5-5",
  "content": "## What happened\n…",
  "notice": null,
  "redacted": true,
  "inputTokens": 812,
  "outputTokens": 431
}
```

`source: "FALLBACK"` means no provider is configured: `content` comes from built-in rules and `notice`
says so explicitly. `redacted: true` means secrets were removed from your input before it was used.

### Health

`GET /actuator/health` → `{"status":"UP"}` (public, no details).
