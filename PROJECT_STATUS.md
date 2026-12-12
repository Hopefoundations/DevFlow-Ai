# DevFlow AI — Project Status

_Last updated: 2026-12-12_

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
| 9 | Frontend (React 19 + TypeScript + Vite + Tailwind 4): 10 pages, dark/light theme, Kanban drag-and-drop, API client, charts | ✅ Done | Vitest (33 tests), type-check, production build, API smoke test through the Vite proxy |
| 10 | Docker deployment, documentation, final verification | ✅ Done | `docker compose up -d --build` + end-to-end script through nginx (below) |

## Test results (2026-12-12)

| Suite | Command | Result |
|-------|---------|--------|
| Backend unit | `backend\mvnw.cmd test` | **83 passed**, 0 failed, 0 skipped |
| Backend integration (Testcontainers, PostgreSQL 17) | `backend\mvnw.cmd verify` | **21 passed**, 0 failed, 0 skipped. Run without Docker: in a temporary copy whose only change was to use a real PostgreSQL 17.12 instead of Testcontainers |
| Frontend | `npm test` | **33 passed** (7 files) |
| Frontend type-check + build | `npm run build` | OK, no warnings. Main JS file 443 KB (142 KB gzipped), down from 699 KB (210 KB); each page is a separate file |
| Browser end-to-end (Playwright): 25 tests × desktop Chrome 1440×900, desktop Firefox 1280×800, phone (Pixel 7, 412×915, touch) | `npm run e2e` | **75 passed** (25 per browser), 0 failed, 0 skipped, 0 flaky, in each of four consecutive runs. Run against a local stack without Docker (see below) |

The browser tests cover sign-in, projects, the Kanban board, API requests, environments with secret variables,
collections, webhooks, GitHub demo mode, the AI fallback and the look of every page. With GitHub demo mode switched
off on the server, the three demo tests are skipped (checked in Chrome: 22 passed, 3 skipped).

Every test fails on an uncaught or console error and on any failed request it didn't announce. The fourth run
recorded the browser consoles: no page errors, and 28 console errors (14 in Chrome, 14 on the Pixel 7), all of them
the browser reporting a failure that a test causes on purpose (wrong password, blocked address, simulated outage, …).
Firefox doesn't write failed requests to the console; nginx's log shows the same server responses there.

**Local stack used on 2026-12-12.** Docker was not available, so the tests ran against the real backend jar, a
temporary PostgreSQL 17.12 and the production frontend build, served by a real nginx 1.29.8 for Windows using this
project's `nginx.conf` with only the addresses and folder changed. Rate limits and SSRF protection were at their
production settings. Also checked through this nginx: security headers, 404 for missing assets, 413 above 2 MB, and
that forged `X-Real-IP` headers don't get past the login limit.

### Bugs found by the browser tests and screenshot review (all fixed)

| Bug | Cause | Fix |
|-----|-------|-----|
| AI Assistant page crashed ("l is not a function") after sending a message | An effect returned the result of `scrollIntoView`, which current Chrome returns as a Promise; React then tried to call it as a cleanup | Effect body no longer returns a value |
| After signing in, users always landed on the Dashboard instead of the page they asked for | Two competing redirects after login; the route guard's `/` won | One redirect, in the route guard, honouring the requested page |
| Filter dropdowns stretched to full width and stacked vertically | Inputs always had `w-full`, which beat a caller's `w-48` in Tailwind's stylesheet order | Default width/height apply only when the caller sets none (unit-tested) |
| Kanban board needed sideways scrolling on 1440 px and 1280 px screens; a filter label was cut off | Columns at least 240 px wide; method filter too narrow | 180 px minimum columns (all five fit from 1280 px; phones scroll the board sideways); wider filter |
| Toast stack blocked clicks in the gaps around notifications | Container caught mouse events | Only the toasts themselves catch the mouse |
| On phones, Dashboard and Monitoring cards and charts ran off the right edge of the screen | Page grids defined columns only from a breakpoint up; below it the single column grew to fit a long URL or a chart's initial 600 px width | All 12 responsive page grids now start from one screen-width column (`grid-cols-1`); the tests assert no page is wider than the screen |
| The Log out button had no accessible name on phones (its text is hidden there) | Name came only from the visible text | `aria-label` and tooltip |
| The Tasks page told phone users to drag cards, which touch screens can't do | — | Hint also mentions opening a card to change its status (tested on the phone) |
| On phones, collections, folders, saved requests and GitHub repositories could not be deleted, and collections could not be exported or given folders | Those buttons appeared only on mouse hover, so touch screens never showed them and the Tab key skipped them | Transparent until hover only on devices that can hover; also shown on keyboard focus |
| After deleting the selected API environment, every request failed with "Environment not found" although the menu said "No environment" | The page kept sending the deleted environment's id | An environment that no longer exists counts as none selected |
| An undefined `{{variable}}` in the request URL was reported only as "Invalid URL" | The URL was built before missing variables were checked | The server checks first and names every missing variable |
| GitHub demo data ignored the open/closed filter | The sample lists were returned unfiltered | Same filter rules as the real GitHub client; a merged sample pull request was added so "closed" has something to show |
| After deleting a collection, or removing a GitHub repository, the page asked for it once more and got a 404 | The page refreshed the deleted collection's contents; the repository page fell back to a stale list that still had the removed one first | The deleted item leaves the cached list before anything is refreshed |
| A request stayed linked to its saved copy after that copy was deleted or the workspace was switched, so it could no longer be sent | The editor kept the old ids | The editor keeps the text but treats it as a new, unsaved request |
| After deleting the webhook endpoint that the delivery log was filtered by, the log stayed empty | The filter kept the deleted endpoint's id | An endpoint that no longer exists counts as no filter |
| A missing `/assets/` file was answered with a 404 marked as cacheable | `always` on the `Cache-Control` header in `nginx.conf` | Only files that exist are marked cacheable |

### Docker stack end-to-end (through nginx on http://localhost:3000)

| Check | Result |
|-------|--------|
| SPA deep link (`/monitoring`) | 200, CSP + `X-Frame-Options: DENY` + `no-cache` |
| Backend port 8080 from the host | not reachable (as intended) |
| Register → refresh via HttpOnly cookie | 201 → 200 |
| Webhook receive URL | `http://localhost:3000/api/hooks/…` |
| Signed webhook delivery / same delivery again | 202 `PROCESSED` / 200 `duplicate` |
| 12 logins with forged `X-Real-IP` headers | first 10 → 401, then 429 (spoofing does not bypass the rate limit) |
| Security headers on `/`, SPA routes and `/api/*` | each present exactly once, except `Content-Security-Policy` on `/api/*`: the backend and nginx both send one, and browsers apply both |

## Not verified

- **The changes of 2026-12-12 in Docker.** The Docker table above is older. The images, `docker-compose.yml` (start
  order, health checks, container network) and the 14 newest browser tests have not been run in Docker with the current
  code; only the YAML syntax, variable names and `nginx.conf` were checked. GitHub Actions does the rest on the next push.
- **Safari, tablets and real phones.** The browser tests cover desktop Chrome, desktop Firefox and an emulated
  phone (Chrome with a Pixel 7 screen and touch); Safari (WebKit) and physical devices were not tested.
  Phone screenshots show the first screen of each page; the lower parts of long pages are covered by the
  "not wider than the screen" check, not by eye.
- **GitHub OAuth login flow.** Needs a GitHub OAuth App (`GITHUB_CLIENT_ID` / `GITHUB_CLIENT_SECRET`).
  Without it the API correctly returns `409 NOT_CONFIGURED`; demo mode and personal-access-token connect work.
- **Real AI responses.** Needs an Anthropic or OpenAI-compatible API key. Without it the assistant returns
  the clearly-labelled built-in fallback. The adapters compile against the official SDK and are tested with mocks.

## Known limitations

- Rate limiting is in-memory and per backend instance (fine for one instance; use Redis/Bucket4j for several).
- Disconnecting GitHub deletes the stored token but does not revoke it on GitHub's side.
- Webhooks are inbound only (the data model has a `direction` column ready for outbound).
- Creating a folder in the API Workspace uses the browser's built-in prompt dialog rather than a styled modal.
- No email verification, password reset or MFA.
- CSP allows inline scripts for the small theme script that prevents a light/dark flash.
- The Docker stack serves plain HTTP; put a TLS proxy in front and set `DEVFLOW_COOKIE_SECURE=true` before exposing it.

See [docs/SECURITY.md](docs/SECURITY.md#known-limitations) for impact and fixes.

## Possible next steps

1. Outbound webhooks (reuse signing and retry logic).
2. Redis-backed rate limiting for multi-instance deployments.

When adding browser tests, extend the existing signed-in journey in `frontend/e2e/devflow.spec.ts`. Each browser
uses three of the ten sign-ins allowed per minute and IP address, so three browsers already use nine.
