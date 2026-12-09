# DevFlow AI — Project Status

_Last updated: 2026-12-09_

## Milestones

| # | Milestone | Status | Verified by |
|---|-----------|--------|-------------|
| 1 | Foundation (Spring Boot, PostgreSQL, Flyway, Docker Compose, config, errors) | ✅ Done | App boots, Flyway V1–V3 apply, Hibernate `validate` passes |
| 2 | Authentication (register/login/logout, JWT, refresh rotation, RBAC) | ✅ Done | `AuthFlowIT` (7 tests) + manual smoke test |
| 3 | Workspaces & Projects (CRUD, members, roles, isolation, activity) | ✅ Done | `WorkspaceIsolationIT` + smoke test |
| 4 | Tasks (Kanban, move/reorder, comments, filters) | ✅ Done | `TaskKanbanIT` |
| 5 | API Workspace (collections, folders, requests, environments, execution, SSRF, import/export) | ✅ Done | `ApiExecutionIT`, `SsrfProtectionIT`, `NetworkPolicyTest` (53 cases) |
| 6 | Monitoring & Webhooks (logs, metrics, signed inbound webhooks, retries, idempotency) | ✅ Done | `WebhookIT`, `WebhookSignatureVerifierTest`, smoke test |
| 7 | GitHub (OAuth, PAT, encrypted tokens, repos, branches, commits, PRs, task links, demo mode) | ✅ Done | `GithubAndAiConfigIT` + smoke test (real GitHub API rejected a bogus token correctly) |
| 8 | AI Assistant (provider-neutral, Anthropic + OpenAI-compatible, redaction, labelled fallback) | ✅ Done | `AiAssistantServiceTest`, `FallbackExplainerTest`, `GithubAndAiConfigIT` |
| — | Dashboard API (real aggregates) | ✅ Done | `TaskKanbanIT` asserts dashboard numbers |
| 9 | Frontend (React 19 + TypeScript + Vite + Tailwind 4): 10 pages, dark/light theme, Kanban drag-and-drop, API client, charts | ✅ Done | Vitest (17 tests), type-check, production build, API smoke test through the Vite proxy |
| 10 | Docker deployment, documentation, final verification | ✅ Done | `docker compose up -d --build` + end-to-end script through nginx (below) |

## Test results (final run, 2026-12-09)

| Suite | Command | Result |
|-------|---------|--------|
| Backend unit | `backend\mvnw.cmd test` | **78 passed**, 0 failed, 0 skipped |
| Backend integration (Testcontainers, PostgreSQL 17) | `backend\mvnw.cmd verify` | **20 passed**, 0 failed, 0 skipped |
| Frontend | `npm test` | **19 passed** (3 files) |
| Frontend type-check + build | `npm run build` | OK (one warning: single 698 KB JS chunk, 210 KB gzipped) |
| Browser end-to-end (Playwright, Chromium, Docker stack) | `npm run e2e` | **11 passed**, three consecutive runs |

### Bugs found by the browser tests and screenshot review (all fixed)

| Bug | Cause | Fix |
|-----|-------|-----|
| AI Assistant page crashed ("l is not a function") after sending a message | An effect returned the result of `scrollIntoView`, which current Chrome returns as a Promise; React then tried to call it as a cleanup | Effect body no longer returns a value |
| After signing in, users always landed on the Dashboard instead of the page they asked for | Two competing redirects after login; the route guard's `/` won | One redirect, in the route guard, honouring the requested page |
| Filter dropdowns stretched to full width and stacked vertically | Inputs always had `w-full`, which beat a caller's `w-48` in Tailwind's stylesheet order | Default width/height apply only when the caller sets none (unit-tested) |
| Kanban board needed sideways scrolling on a 1440 px screen; a filter label was cut off | Columns at least 240 px wide; method filter too narrow | 200 px minimum columns; wider filter |
| Toast stack blocked clicks in the gaps around notifications | Container caught mouse events | Only the toasts themselves catch the mouse |

### Docker stack end-to-end (through nginx on http://localhost:3000)

| Check | Result |
|-------|--------|
| SPA deep link (`/monitoring`) | 200, CSP + `X-Frame-Options: DENY` + `no-cache` |
| Backend port 8080 from the host | not reachable (as intended) |
| Register → refresh via HttpOnly cookie | 201 → 200 |
| Webhook receive URL | `http://localhost:3000/api/hooks/…` |
| Signed webhook delivery / same delivery again | 202 `PROCESSED` / 200 `duplicate` |
| 12 logins with forged `X-Real-IP` headers | first 10 → 401, then 429 (spoofing does not bypass the rate limit) |
| Security headers on `/`, SPA routes and `/api/*` | each present exactly once |

## Not verified

- **Browsers other than Chromium, and small screens.** The end-to-end tests and the screenshot review
  (all 10 pages, light and dark) used desktop Chromium at 1440×900 only.
- **GitHub OAuth login flow.** Needs a GitHub OAuth App (`GITHUB_CLIENT_ID` / `GITHUB_CLIENT_SECRET`).
  Without it the API correctly returns `409 NOT_CONFIGURED`; demo mode and personal-access-token connect work.
- **Real AI responses.** Needs an Anthropic or OpenAI-compatible API key. Without it the assistant returns
  the clearly-labelled built-in fallback. The adapters compile against the official SDK and are tested with mocks.

## Known limitations

- Rate limiting is in-memory and per backend instance (fine for one instance; use Redis/Bucket4j for several).
- Disconnecting GitHub deletes the stored token but does not revoke it on GitHub's side.
- Webhooks are inbound only (the data model has a `direction` column ready for outbound).
- The frontend ships as one 698 KB JavaScript bundle; route-level code splitting would speed up first load.
- Creating a folder in the API Workspace uses the browser's built-in prompt dialog rather than a styled modal.
- No email verification, password reset or MFA.
- CSP allows inline scripts for the small theme script that prevents a light/dark flash.
- The Docker stack serves plain HTTP; put a TLS proxy in front and set `DEVFLOW_COOKIE_SECURE=true` before exposing it.

See [docs/SECURITY.md](docs/SECURITY.md#known-limitations) for impact and fixes.

## Possible next steps

1. Confirm the first GitHub Actions run of `.github/workflows/ci.yml` passes (backend, frontend, end-to-end).
2. Route-level code splitting (`React.lazy`) to shrink the initial bundle.
3. Extend the browser tests: webhooks page, GitHub demo mode, environments with secret variables, mobile viewport.
4. Outbound webhooks (reuse signing and retry logic).
5. Redis-backed rate limiting for multi-instance deployments.
