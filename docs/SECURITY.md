# Security

This document lists what DevFlow AI protects against, how, and the known gaps. Each control is
backed by tests where noted.

## What we protect

| Asset | Threat |
|-------|--------|
| User accounts | password guessing, credential stuffing, stolen tokens |
| Workspace data | users reading or changing other teams' data |
| Third-party credentials (GitHub tokens, AI keys, webhook secrets, secret variables) | database leaks, logs, API responses, being sent to an LLM |
| The server and its network | SSRF: making DevFlow call internal services or cloud metadata |
| Webhook pipeline | forged, replayed or flooding deliveries |
| The browser session | XSS, clickjacking, CSRF |

## Authentication

- **Passwords** are hashed with **BCrypt** (Spring's delegating encoder, so the algorithm can be upgraded
  later). Policy: 8–128 characters with at least one letter and one digit. Login errors are identical
  for "no such user" and "wrong password", and an unknown email still runs a BCrypt comparison against
  a dummy hash so response timing doesn't reveal which accounts exist.
- **Access tokens** are JWTs signed with HMAC-SHA256 (`DEVFLOW_JWT_SECRET`, at least 32 characters; the
  app refuses to start otherwise). They expire after 15 minutes and are validated for signature,
  issuer and expiry on every request. The frontend keeps them **in memory only**, never in localStorage.
- **Refresh tokens** are random 384-bit values sent as an `HttpOnly`, `SameSite=Strict` cookie scoped
  to `/api/auth` (`Secure` when `DEVFLOW_COOKIE_SECURE=true`). The database stores only their SHA-256
  hash. They **rotate on every use**; presenting a used token is treated as theft and revokes the
  entire token family (every session descended from that login). Tests: `AuthFlowIT`.
- **Changing your password** revokes all refresh tokens, signing out every device.
- **Global admin** (`/api/admin/**`) is a separate role, granted only to `DEVFLOW_BOOTSTRAP_ADMIN_EMAIL`.

## Authorization and workspace isolation

Every workspace-scoped service method starts with
`WorkspaceAccessService.require(workspaceId, userId, minimumRole)`:

- Not a member → **404**, so outsiders cannot discover which workspace IDs exist.
- Member with too low a role → **403**.
- Child resources (projects, tasks, logs, events…) are always loaded with the workspace ID in the
  query, so knowing another workspace's task ID is useless.

Tests: `WorkspaceIsolationIT` checks cross-workspace reads, writes and role escalation.

## Encryption of stored credentials

GitHub tokens, AI API keys, webhook signing secrets and secret environment variables are encrypted
with **AES-256-GCM** (`DEVFLOW_ENCRYPTION_KEY`, exactly 32 bytes, validated at startup). Each value gets
a fresh random 96-bit IV; GCM also detects tampering. Stored as `v1:<base64>` so the scheme can be
versioned. These values are **never returned by the API**: responses expose only `hasApiKey` /
`hasValue` flags, and webhook secrets are shown once at creation or rotation.
Tests: `EncryptionServiceTest`.

## Secrets never reach logs or the AI

`SensitiveDataRedactor` replaces secrets with `[REDACTED]` before data is stored in execution logs or
sent to an AI provider:

- headers such as `Authorization`, `Cookie`, `X-API-Key`, `X-Auth-Token`, signature headers
- JSON keys and query parameters named like `password`, `secret`, `token`, `api_key`, `auth`, `session`…
- recognisable credential formats: Bearer/Basic values, `sk-…` keys, GitHub `ghp_…`/`github_pat_…`,
  Slack `xox…`, AWS `AKIA…`, `whsec_…`, JWTs and PEM private keys
- in API execution logs, the actual values of the selected environment's secret variables wherever
  they appear in the URL, headers or body (plain or URL-encoded)

The AI response carries `redacted: true` when anything was removed. Tests: `SensitiveDataRedactorTest`,
`AiAssistantServiceTest`, `ApiExecutionIT`.

Server logs never contain request bodies, tokens or keys; unexpected errors are logged server-side
and the client gets a generic message.

## SSRF protection (API Workspace and custom AI base URLs)

The API Workspace deliberately lets users make the server call URLs, so this is the highest-risk feature.

1. **`UrlSafetyValidator`**: only `http`/`https`; no `user:pass@` in URLs; valid port; blocked hostnames
   (`localhost`, `*.local`, `*.internal`, `metadata.google.internal`, `host.docker.internal`,
   Kubernetes service names…).
2. **`NetworkPolicy`** blocks every loopback, private (10/8, 172.16/12, 192.168/16), link-local
   (169.254/16, which includes the **cloud metadata address 169.254.169.254**), carrier-grade NAT,
   multicast, reserved and documentation range, plus IPv6 equivalents (`::1`, `fc00::/7`, `fe80::/10`)
   and IPv4 addresses smuggled inside IPv6 (mapped, compatible, NAT64, 6to4).
3. **`SafeDnsResolver`** applies the same check **at connection time to the IP actually used**, for
   every connection including each redirect hop. This defeats DNS rebinding (a hostname that resolves
   to a public IP during validation and to `127.0.0.1` a moment later) and redirects to internal hosts.
4. **Limits**: connect timeout 5 s, total deadline 15 s by default (max 30 s), response capped at 1 MiB,
   request body max 1 MiB, at most 5 redirects, no cookies, no automatic retries, no system proxy,
   60 executions/min per user.

A workspace's "OpenAI-compatible" AI base URL must be `https` and passes the same checks, and that
client does not follow redirects. (A workspace Anthropic config always uses Anthropic's official endpoint.)
Tests: `NetworkPolicyTest` (53 cases), `SsrfProtectionIT`.

`DEVFLOW_HTTP_ALLOW_PRIVATE_NETWORKS=true` turns this protection off. It exists only for the
integration tests that call a local test server; **never enable it on a shared deployment.**

## Webhooks

- Endpoint URLs contain an unguessable `publicId`, but **trust comes from the HMAC-SHA256 signature**,
  compared in constant time.
- The DevFlow scheme signs `timestamp.body`, and timestamps older or newer than **5 minutes** are
  rejected, which blocks replay of a captured request.
- Payloads over **256 KiB** are refused before being buffered; 120 requests/min per IP.
- Duplicate deliveries are detected by idempotency key, and a database unique index makes this
  race-safe.
- Only an allow-list of headers is stored with each event.

Tests: `WebhookSignatureVerifierTest`, `WebhookIT`.

## GitHub OAuth

- The OAuth `state` parameter is HMAC-signed, bound to the workspace and user, contains a random nonce
  and expires after 10 minutes, which prevents CSRF on the callback.
- Only an ADMIN can connect or disconnect GitHub. The token is validated against GitHub, then encrypted.
- Demo mode (sample data, no token) is only available when `DEVFLOW_GITHUB_DEMO_MODE=true`, and
  everything it returns is labelled DEMO.

## AI usage

- Works with **no** API key. The fallback is always labelled `FALLBACK` with a notice that it is *not*
  AI analysis, so the app never pretends AI ran.
- Input is redacted (above) before it is sent. Rate limits: 20 chats/min per user, 5 connection tests/min.
- Model output is rendered as Markdown with raw HTML disabled, so a model cannot inject scripts.

## Rate limiting

| Scope | Limit |
|-------|-------|
| `POST /api/auth/login` + `/register` | 10 / min per IP |
| `POST /api/auth/refresh` | 30 / min per IP |
| `POST /api/hooks/*` | 120 / min per IP |
| API execution | 60 / min per user |
| AI chat / analyse | 20 / min per user |
| AI connection test | 5 / min per user |

Exceeding a limit returns `429` with `Retry-After`.

**Client IP.** By default the backend uses the TCP peer address. `DEVFLOW_TRUST_FORWARDED_HEADERS=true`
makes it read `X-Real-IP` instead. That is safe **only** when every request goes through a proxy that
overwrites that header. The Docker setup does exactly this: the backend has no published port, and
nginx sets `X-Real-IP $remote_addr`. Verified: 12 login attempts with forged `X-Real-IP` values still
hit the limit after 10.

## Browser security

- **CSRF.** API calls authenticate with a bearer header that other sites cannot attach. The only cookie
  (refresh) is `SameSite=Strict` and limited to `/api/auth`, so cross-site requests never carry it.
- **CORS.** Allow-list from `DEVFLOW_CORS_ALLOWED_ORIGINS`, no wildcards. In Docker the UI and API share
  one origin, so CORS isn't used at all.
- **Headers (nginx).** `Content-Security-Policy` (`default-src 'self'`, `frame-ancestors 'none'`,
  `connect-src 'self'`), `X-Frame-Options: DENY`, `X-Content-Type-Options: nosniff`,
  `Referrer-Policy: strict-origin-when-cross-origin`, `server_tokens off`.
- **XSS.** React escapes output; no `dangerouslySetInnerHTML`; AI Markdown is rendered with HTML skipped.

## Input validation and errors

All request DTOs use Bean Validation (sizes, formats, enums). Body sizes are capped (Tomcat 2 MB,
nginx 2 MB, webhooks 256 KiB, API bodies 1 MiB). Errors are mapped centrally: no stack traces or SQL
ever reach clients (`server.error.include-*: never`).

## Configuration secrets

- No secret is in source code. Everything comes from environment variables or the git-ignored `.env`.
- `.env.example` contains placeholders only.
- The app fails fast at startup if `DEVFLOW_JWT_SECRET` or `DEVFLOW_ENCRYPTION_KEY` is missing or too weak.

## Known limitations

| Limitation | Impact | Possible fix |
|------------|--------|--------------|
| Rate limiter is in memory, per instance | With several backend instances, limits multiply; restarts reset them | Redis-backed Bucket4j |
| Disconnecting GitHub deletes the token locally but doesn't revoke it at GitHub | The token stays valid until the user revokes it in GitHub settings | Call GitHub's token-revocation API with the OAuth App credentials |
| CSP allows `'unsafe-inline'` scripts | Needed for the tiny inline script that applies the theme before first paint | Move it to a file or use a hash-based CSP |
| No email verification or password reset | Anyone can register any address | Add verification tokens + mail delivery |
| No MFA, no account lockout (only IP rate limiting) | Slow distributed guessing is possible | TOTP MFA, per-account throttling |
| Encryption key rotation is manual | Changing the key makes stored secrets unreadable | Re-encrypt job using the `v1:` version prefix |
| TLS is not terminated by this stack | Must not be exposed on the internet as-is | Put a TLS proxy in front and set `DEVFLOW_COOKIE_SECURE=true` |

## Production checklist

- [ ] Serve over HTTPS; set `DEVFLOW_COOKIE_SECURE=true`.
- [ ] Generate fresh `DEVFLOW_JWT_SECRET`, `DEVFLOW_ENCRYPTION_KEY`, `POSTGRES_PASSWORD`; store them in a secret manager.
- [ ] `DEVFLOW_GITHUB_DEMO_MODE=false`, `DEVFLOW_HTTP_ALLOW_PRIVATE_NETWORKS=false`.
- [ ] Set `DEVFLOW_DOCKER_PUBLIC_URL` (or the individual URL variables) to the real HTTPS origin.
- [ ] Keep the backend unreachable except through the proxy if `DEVFLOW_TRUST_FORWARDED_HEADERS=true`.
- [ ] Back up the database **and** the encryption key.
