# Architecture

## The big picture

```
                 Browser (React SPA)
                        │  HTTPS in production
                        ▼
        ┌──────────────────────────────────┐
        │ nginx  (frontend container, :3000) │  serves the built SPA,
        │                                  │  proxies /api/* ─────────┐
        └──────────────────────────────────┘                          │
                                                                      ▼
 External systems ── POST /api/hooks/{id} ──► nginx ──► ┌──────────────────────────┐
                                                        │ Spring Boot backend      │
                                                        │ (not published, :8080)   │
                                                        └──────┬────────┬──────────┘
                                                               │        │ outbound HTTPS
                                                   JDBC        │        ├─► GitHub REST API
                                                               ▼        ├─► Anthropic / OpenAI-compatible API
                                                        ┌────────────┐  └─► User-chosen URLs (API Workspace,
                                                        │ PostgreSQL │        behind SSRF protection)
                                                        └────────────┘
```

- **One public entry point.** In Docker, only nginx is reachable. It serves the static frontend and
  forwards `/api/*` to the backend over the internal Docker network. The browser therefore talks to
  a single origin, which keeps cookies simple (`SameSite=Strict` works) and means CORS is not needed
  in practice.
- **In development** the Vite dev server plays nginx's role: it serves the SPA on `:5173` and proxies
  `/api` to the backend on `:8080`.

## Backend

Spring Boot 3.5 on Java 21 with virtual threads enabled, so blocking I/O (outbound HTTP calls, AI
requests) does not tie up a scarce thread pool.

### Package layout: by feature, then by layer

```
com.devflow
├── auth          register/login/refresh/logout, users, password change
├── workspace     workspaces, members, roles, WorkspaceAccessService (the isolation guard)
├── project       projects and project members
├── task          Kanban tasks, ordering, comments
├── activity      activity feed written by the other modules
├── apiclient     API Workspace: collections, folders, requests, environments
│   └── execution   HttpExecutor, UrlSafetyValidator, NetworkPolicy, SafeDnsResolver, VariableResolver
├── monitoring    execution log search and metrics
├── webhook       endpoint management, public receiver, signature verifier, processor + retries
├── github        connection (OAuth / token / demo), repositories, task links
│   └── client      GithubGateway interface; GithubApiClient (real) and DemoGithubGateway (mock)
├── ai            provider config, assistant service, FallbackExplainer
│   └── provider    LlmProvider interface; AnthropicLlmProvider, OpenAiCompatibleLlmProvider
├── dashboard     aggregate read model
├── common        crypto (AES-GCM), error handling, rate limiting, redaction, paging
└── config        SecurityConfig, typed DevFlowProperties
```

Each feature has `web` (controllers, thin), `service` (business rules and authorization), `repository`
(Spring Data JPA), `domain` (entities) and `dto` (request/response records). Controllers never return
JPA entities: everything leaving the API is a DTO, so internal columns such as encrypted tokens can
never leak by accident.

### Request lifecycle

1. **`RateLimitFilter`** throttles sensitive paths per client IP (login/register, refresh, webhook receiver).
2. **Spring Security** validates the `Authorization: Bearer <JWT>` header (signature, issuer, expiry).
   Public paths are `POST /api/auth/{register,login,refresh,logout}`, `POST /api/hooks/**`, the GitHub
   OAuth callback and `/actuator/health`. `/api/admin/**` additionally requires the global `ADMIN` role.
3. **The controller** extracts the user id with `CurrentUser.id()` and calls a service.
4. **The service** first calls `WorkspaceAccessService.require(workspaceId, userId, minimumRole)`. If the user
   is not a member it throws **404** (so outsiders cannot even learn that a workspace exists); if the
   role is too low it throws **403**. Every query is then scoped by `workspace_id`.
5. **`GlobalExceptionHandler`** turns any exception into the standard error JSON. Unexpected errors are
   logged server-side and returned as a generic 500 without internal details.

### Key design decisions (in plain language)

| Decision | Why |
|----------|-----|
| **Flyway owns the schema; Hibernate only validates** | Database changes are versioned SQL files reviewed like code. Hibernate never silently alters production tables. |
| **Short-lived access token in memory + refresh token in an HttpOnly cookie** | JavaScript (and therefore an XSS bug) cannot read the refresh token. The 15-minute access token limits damage if it leaks. Refresh tokens rotate on every use and a reused one revokes the whole login. |
| **Workspace isolation in the service layer, not just the UI** | The UI hiding a button is not security. Every service method checks membership before touching data. |
| **AES-GCM for third-party secrets** | GitHub tokens, AI keys, webhook secrets and secret environment variables must be usable by the server (so they cannot be hashed) but must not be readable from a database dump. |
| **Provider-neutral AI behind `LlmProvider`** | The assistant code doesn't care which vendor answers. Adding a provider is one class. |
| **Honest fallback** | Without a provider, a deterministic rule-based explainer answers, and every response is labelled `FALLBACK` with a notice that it is not AI analysis. |
| **GitHub behind `GithubGateway`** | The demo gateway serves labelled sample data in development without touching the network; the real client is used for OAuth/token connections. |
| **Synchronous webhook processing + scheduled retries** | Simple and observable. An event is stored first, then processed; failures get exponential back-off (1, 2, 4, 8… minutes) from a scheduler that runs every minute. |
| **In-memory rate limiter** | Good enough for a single instance; documented as a limitation for scaling out. |

### Outbound HTTP (API Workspace)

`ApiExecutionService` → `VariableResolver` (substitutes `{{vars}}`, decrypting secrets only in memory)
→ `UrlSafetyValidator` (scheme, port, hostname rules) → `HttpExecutor` (Apache HttpClient 5).
`HttpExecutor` plugs `SafeDnsResolver` into the connection manager, so **every** connection,
including each redirect hop, is checked against `NetworkPolicy` using the IP actually being connected
to. That defeats DNS-rebinding tricks. Other controls: connect timeout, a hard total deadline, a 1 MiB
response cap, at most 5 redirects, no cookies, no automatic retries. The result is redacted and stored
in `api_execution_logs`, which also feeds Monitoring and the Dashboard.

### Webhook pipeline

```
POST /api/hooks/{publicId}
  → size check (256 KiB) → look up endpoint by unguessable publicId
  → verify HMAC signature (constant-time) + timestamp window
      ✗ → store REJECTED event, return 401
  → derive idempotency key (Idempotency-Key, X-DevFlow-Event-Id, X-GitHub-Delivery … or body hash)
      already seen → return 200 {"status":"duplicate"}
  → store RECEIVED → WebhookProcessor.process()  → PROCESSED (202) or FAILED (retry scheduled)
```

## Frontend

React 19 + TypeScript, built by Vite, styled with Tailwind CSS 4.

```
frontend/src
├── lib/          api.ts (Axios client, token handling), types.ts (DTO types), format.ts, theme.tsx
├── auth/         AuthProvider: restores the session on load via the refresh cookie
├── workspace/    WorkspaceProvider: current workspace, remembered in localStorage
├── components/   ui.tsx (design-system primitives), charts.tsx, Layout, pageLoading.tsx, toast, and pieces shared by pages
└── pages/        one file per screen (Dashboard, Projects, Tasks, API Workspace, Monitoring, …)
```

- **Code splitting.** `App.tsx` loads every page with `React.lazy` (through `lazyPage`), so the browser downloads
  a page's code the first time it is opened. `PageOutlet` shows the loading state inside the layout, and a page
  that can't be downloaded (offline, or a newer version was deployed) offers a Reload button. Pages must not
  import from each other, or their code ends up bundled together: shared pieces go in `components/`.
- **Server state** lives in TanStack Query (caching, refetching, invalidation after mutations).
  There is no global store beyond auth, workspace and theme contexts. After a delete, first take the item out of
  the cached list (`setQueryData`) and only then refetch: refreshing the deleted item's own query asks the server
  for something that is gone and gets a 404. Don't keep the id of something deletable without checking that it
  still exists.
- **Auth flow.** The access token is kept only in memory. On page load, `AuthProvider` calls
  `/api/auth/refresh`; the browser sends the HttpOnly cookie automatically. When any request gets
  `401`, the Axios interceptor performs **one** refresh (shared by all concurrent requests) and retries.
- **Charts** are hand-built SVG components with a validated colour palette, legends, hover tooltips
  and a table view for every chart (for accessibility and exact numbers).
- **AI answers** are rendered as Markdown with raw HTML disabled, so model output cannot inject markup.

## Testing strategy

| Layer | Tool | What it covers |
|-------|------|----------------|
| Backend unit | JUnit 5, Mockito | SSRF network policy (53 cases), encryption, webhook signatures, redaction, variable resolution, GitHub demo filters, fallback explainer, AI service |
| Backend integration | Spring Boot Test + **Testcontainers** (real PostgreSQL 17) | Auth flow and token rotation, workspace isolation, Kanban, webhooks, GitHub/AI config, API execution against a local test server, SSRF blocking |
| Frontend | Vitest + Testing Library | Token refresh single-flight, 401 retry, error mapping, AI answer labelling, chart table view, key/value editor, form-field sizing, lazy page loading and download failure, no requests for something just deleted (collections, requests, environments, GitHub repositories, webhook endpoints) |
| End-to-end | **Playwright** against the running stack, in desktop Chrome, desktop Firefox and a phone-sized Chrome with touch | A full user journey: login redirect, registration, project, moving a Kanban card (drag-and-drop on desktop, the task view on the phone) persisted across reload, comments, SSRF block in the UI, failed request in monitoring, AI fallback labelling, environments (secrets stay masked), collections, webhooks (signed, forged and duplicate deliveries), GitHub demo mode, recovery from server errors, sign-out/in with return to the requested page, every page in light and dark mode with nothing wider than the screen. Every test fails on an uncaught or console error, or on a failed request it didn't announce with `expectFailures` |

Integration tests run against a real database because many guarantees (unique indexes, idempotency,
cascade deletes, Flyway migrations) live in PostgreSQL and cannot be trusted to an in-memory substitute.
