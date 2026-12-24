# Nexxauth

Multi-tenant authentication backend for the Nexxserve platform. A **platform** is a
tenant run by **console accounts** (email + password) that are its members, each
with a role (`SUPER_USER` / `READ_ONLY`); one account can belong to several platforms;
under each platform live **organisations**, which have their own RBAC, their own users,
their own password policy, and their own JWT signing keys. The two auth systems
(platform and organisation) are fully independent and never mix.

Production-grade structure: controller → service → repository layers, MapStruct
mappers, Flyway-versioned schema on PostgreSQL, JWT access + rotating refresh tokens
with reuse detection, per-IP rate limiting, a request-scoped audit trail, and a unified
error shape.

- [Domain model](#domain-model)
- [The two auth stacks](#the-two-auth-stacks)
- [Tech stack](#tech-stack)
- [Quick start](#quick-start)
- [Configuration](#configuration)
- [API reference](#api-reference)
- [Access control](#access-control)
- [Tokens](#tokens)
- [Security & hardening](#security--hardening)
- [Observability](#observability)
- [Testing](#testing)
- [CI/CD](#cicd)
- [Versioning](#versioning)
- [Flow documentation](#flow-documentation)

---

## Domain model

```
PlatformUser (console account: email + password, may belong to several platforms)
Platform (name, slug — slug immutable after creation)
 ├─ PlatformMembership (account + role: SUPER_USER | READ_ONLY)
 ├─ PlatformInvitation (email + role, hashed one-time token, 7-day expiry)
 └─ Organisation (name, slug, description, useEmailAsUsername)
     ├─ OrganisationAuthConfig    (authType + password rules, one row per org)
     ├─ OrganisationSessionSettings (access/refresh TTLs + max sessions, one row per org)
     ├─ OrganisationRole          (name + Permission[]; permissions fixed in app)
     ├─ OrganisationUser          (identifier + optional password auth, roles)
     │    ├─ OrganisationPasswordHistory (last N password hashes)
     │    └─ OrganisationRefreshToken (rotating sessions; evicted when over the limit)
     └─ OrganisationSigningKey    (org's own RSA keypair; rotated on demand)
```

**Console accounts** authenticate with email + password; their power on a platform
comes from their membership there (super user writes, read-only members read), looked
up on every request, so a role change or removal applies at once. **Organisation users** are managed data with
org-level authentication: they log in with the org's identifier (username, or email
when the org enables `useEmailAsUsername`) and receive access tokens signed by the
**organisation's own RSA key**. An org user can belong to several organisations (one
row per org) but never to none; org users are never platform users.

## The two auth stacks

| | Platform | Organisation |
|---|---|---|
| Endpoints | `/auth/*` (origin root) | `/auth/*` (under the project base) |
| Identifier | email (unique globally) | username or email (unique per org) |
| Access token | HS256 (shared secret) | RS256 (per-org keypair, `kid` in header) |
| Refresh token | rotating + reuse detection | rotating + reuse detection |
| Roles | `SUPER_USER` / `READ_ONLY` (per platform membership) | any number of org roles → permissions |
| Password policy | app-fixed (8–72) | per-org `auth-config` (length, expiry, history) |
| Session settings | app-fixed (15m / 7d) | per-org `session-settings` (TTLs, max sessions) |
| Rate limiting | own buckets | separate `org-*` buckets |

Platform tokens work on org routes as the admin path (members read, super users
write); org tokens are **rejected on platform routes** (401) and only ever apply
inside their own organisation.

## Tech stack

- **Java 21 / Spring Boot 4.1** — Web MVC, Security, Data JPA, Validation, Actuator, Flyway
- **PostgreSQL 16** via Docker Compose (H2 in PostgreSQL mode for tests)
- **JWT** — `jjwt` 0.12 (platform HS256; per-org RS256 with key rotation)
- **MapStruct 1.6** + Lombok — no hand-written DTO mapping
- **Bucket4j** — token-bucket rate limiting, in memory (Caffeine) or shared in Redis
- **Flyway** — versioned schema migrations (`src/main/resources/db/migration`)

## Project layout

`src/main/java/com/nexxserve/nexxauth/`:

| Package | Contents |
|---|---|
| `controller/platform` | platform console API: `/auth`, platforms, members, invitations, logs, Nexxnotify admin |
| `controller/organisation` | organisation management: orgs, users, roles, clients, keys, sessions, settings, templates |
| `controller/orgauth` | the public org sign-in API used by client apps (`/{slug}/auth/...`) |
| `service/platform` | platform accounts and their sign-in |
| `service/organisation` | organisations and their configuration, clients, roles, signing keys |
| `service/orgauth` | org sign-in: `OrganisationAuthService` (login, refresh, logout), `OrgRegistrationService`, `OrgAccountDeletionService`, `OrgAuthGate` (client, captcha and network policy), `OrgSessionIssuer` (tokens) |
| `service/verification` | codes and links: address verification, login challenges (2FA), password reset |
| `service/orguser` | org user management: profile, addresses, deletion and the 30-day purge |
| `service/notify` | Nexxnotify client, its message templates, signed lifecycle webhooks |
| `service/audit`, `service/token`, `service/maintenance` | audit log, refresh-token rotation, scheduled jobs and startup backfills |
| `security` | `SecurityConfig`, principals, security alerts |
| `security/jwt`, `security/client`, `security/ratelimit`, `security/lockout`, `security/web` | token signing and parsing, client tokens and CORS, rate limits, account lockout, HTTP filters |
| `entity`, `repository`, `dto`, `mapper`, `exception`, `validation`, `util` | JPA model, Spring Data repositories, API bodies, MapStruct mappers, error types, validators, helpers |

`web/` holds the Next.js portal and `docs/` the API and flow documentation.

## Quick start

```bash
docker compose up -d          # PostgreSQL 16 on localhost:5432 (db/user/pass: nexxauth)
./gradlew bootRun             # app on :8080 (actuator health as subpath: /actuator/health)
```

Spring Boot's docker-compose integration starts the container and wires the
datasource automatically. Disable it with `SPRING_DOCKER_COMPOSE_ENABLED=false`
if you manage Postgres yourself.

**First requests — sign up, then create a platform (you become its super user):**

```bash
curl -X POST http://localhost:8080/auth/register \
  -H 'Content-Type: application/json' \
  -d '{"firstName":"Ada","lastName":"Lovelace","email":"ada@nexx.io",
       "password":"sup3r-secret"}'

curl -X POST http://localhost:8080/platforms \
  -H "Authorization: Bearer $ACCESS_TOKEN" -H 'Content-Type: application/json' \
  -d '{"name":"Analytical Engines"}'
```

The `slug` is optional: omitted, it is derived from the name and made unique if
needed (root API paths such as `auth` or `platforms` are never used). It can never
be changed afterwards. An account that has joined no platform 60 minutes after
sign-up — and has no open invitation — is deleted.

**Then log in and use the access token:**

```bash
curl -X POST http://localhost:8080/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"email":"ada@nexx.io","password":"sup3r-secret"}'
# → { accessToken, refreshToken, tokenType, expiresInSeconds, user }

curl http://localhost:8080/analytical-engines \
  -H "Authorization: Bearer $ACCESS_TOKEN"
```

## Configuration

Everything lives in `src/main/resources/application.properties` (dev) and
`application-prod.properties` (activate with `SPRING_PROFILES_ACTIVE=prod`).
Overridable via environment variables.

| Setting | Default | Meaning |
|---|---|---|
| `JWT_SECRET` | dev secret (base64, 384-bit) | HS256 platform signing key — **must** be set in prod |
| `app.jwt.access-token-ttl` | `15m` | access token lifetime |
| `app.jwt.refresh-token-ttl` | `7d` | refresh token lifetime |
| `app.rate-limit.enabled` | `true` | master switch |
| `app.rate-limit.login.capacity` / `refill-per-minute` | `5` / `1` | platform + org login bucket |
| `app.rate-limit.register.capacity` / `refill-per-minute` | `3` / `1` | platform + org register bucket |
| `app.rate-limit.refresh.capacity` / `refill-per-minute` | `10` / `2` | platform + org refresh bucket |
| `server.forward-headers-strategy` | `native` | client IP/scheme from `X-Forwarded-*`, trusting only proxies in `server.tomcat.remoteip.internal-proxies` (private ranges by default) |
| `app.rate-limit.store` | `in-memory` | bucket store: `in-memory` (single instance, Caffeine) or `redis` (shared store for horizontal scaling — see below) |
| `CAVGO_AUTH_WEBHOOK_URL` (or `CAVGO_WEBHOOK_URL`) | — | optional signed lifecycle webhook receiver (e.g. `https://api.gocavgo.com/main/webhooks/nexxauth/events`); tokens are RS256-signed with the org key and carry `aud: org:<id>`. Default receiver: an organisation's own `webhookUrl` (`PATCH .../organisations/{id}`, public https only) takes precedence |
| `SIGNING_KEY_ENCRYPTION_KEY` | derived from `JWT_SECRET` | base64 of 32 bytes; encrypts organisation private signing keys in the database |
| `RATE_LIMIT_STORE` / `REDIS_URL` / `REDIS_VERIFY_PEER` | `in-memory` / — / `true` | use `redis` with more than one instance; Heroku Redis needs `REDIS_VERIFY_PEER=false` |
| `SECURITY_ALERT_WEBHOOK_URL` | — | Slack/Discord incoming webhook for security alerts (also always logged as `SECURITY_ALERT`) |
| `SERVER_TOMCAT_REMOTEIP_INTERNAL_PROXIES` | private + loopback ranges | proxies whose `X-Forwarded-For` is trusted; set it only if your proxy has a public IP |
| `app.http.max-body-bytes` | `65536` | max request body size (larger → 413, DoS guard) |
| — | — | actuator health served on main port (8080) as /actuator/health |
| `spring.jpa.hibernate.ddl-auto` | `validate` | schema is owned by Flyway; Hibernate only validates |
| `BACKEND_PUBLIC_URL` | — | public origin of the API (e.g. `https://auth.example.com`). Drives the copyable project base URL shown on the dashboards (`BACKEND_PUBLIC_URL` + the platform segment — no `/api/v1`, Supabase-style) and returned as `apiBaseUrl` from the platform details endpoint. Unset → the row is omitted |

**Dashboards API URL.** Each project's base URL is fixed (`BACKEND_PUBLIC_URL`
plus the platform segment) and shown copyable on the console overview and org
dashboards (no `/api/v1` prefix) — every org endpoint lives under it
(`/organisations/{organisationId}/...`). See `docs/CLIENT_API.md`.

**Rate-limit store & scaling.** The default `in-memory` store (Caffeine) keeps each
instance's buckets local — correct for a single instance. To share buckets across
horizontally scaled instances, set `app.rate-limit.store=redis` and point it at the
Redis instance (`app.rate-limit.redis.host/port/password/ssl`); the repo's
`compose.yaml` includes a `redis` service for this. Only the Redis-backed store gives
correct per-IP throttling once more than one instance serves traffic.

**Production:** `SPRING_PROFILES_ACTIVE=prod` switches to ECS-structured JSON logging
(console + rotating file at `/var/log/nexxauth/nexxauth.log`, 50 MB × 14) and tones
down noisy frameworks. Every log line carries the `requestId` MDC value.

## API reference

All endpoints are at the clean root origin, with no `/api/v1` prefix.
Platform-wide endpoints (`/auth/*`, `/platforms`, `/invitations/*`, `/slug-suggestions`) live at
the origin root; everything else is under your **project base URL** — the origin
plus the platform segment, shown copyable on the dashboards. Paths below are
relative to that base. Errors always use the unified shape:

```json
{ "timestamp": "...", "status": 401, "error": "Unauthorized",
  "message": "Authentication required", "path": "/...", "requestId": "..." }
```

### Platform auth — `/auth`

| Method & path | Auth | Description |
|---|---|---|
| `POST /auth/register` | public | creates a console account (no platform yet), returns tokens |
| `POST /auth/login` | public | email + password → tokens |
| `POST /auth/refresh` | public | rotates the refresh token, returns fresh tokens |
| `POST /auth/logout` | public | revokes the refresh token (idempotent, 204) |
| `GET /auth/me` | any platform user | own profile, with `platforms` (slug, name, role of each membership) |
| `PATCH /auth/me` | any platform user | update own first/last name, phone |
| `POST /auth/me/password` | any platform user | change own password; revokes all sessions |

### Platforms, members and invitations

| Method & path | Auth | Description |
|---|---|---|
| `POST /platforms` | signed in | create a platform; the creator becomes its `SUPER_USER` *(origin root)* |
| `GET /` | member | platform details + member count (the project base itself) |
| `GET /members` | member | members and their roles |
| `PATCH /members/{accountId}` | super user | change a member's role |
| `DELETE /members/{accountId}` | super user | remove a member (their account is kept) |
| `DELETE /members/me` | member | leave the platform |
| `POST /invitations` | super user | invite `{email, role}`; returns the invitation and its one-time `token` |
| `GET /invitations` | super user | pending invitations |
| `POST /invitations/{id}/resend` | super user | new token and expiry (the old link stops working) |
| `DELETE /invitations/{id}` | super user | revoke |
| `POST /invitations/preview` | public | `{token}` → platform, email, role *(origin root)* |
| `POST /invitations/accept` / `decline` | signed in with the invited email | `{token}` *(origin root)* |

A platform must keep at least one super user: demoting, removing or leaving as the
last one returns 409. Invitation tokens are stored only as SHA-256 hashes, work once,
expire after 7 days and only for the invited email; an invalid, used or expired token
always gets the same 404. Nexxauth does not email invitations yet: the console shows
the link (`/invite/{token}`) once, for the admin to send. A platform you are not a
member of answers 403, whether or not it exists.

### Organisations — under the project base URL

**External clients** call these endpoints **without** `{organisationId}` in the
path — the organisation is resolved from the `X-Client-Id` header. **Platform
users** (admin console) include `{organisationId}` in the path and authenticate
with a platform JWT.

| Method & path | Auth | Description |
|---|---|---|
| `GET /organisations` | platform member | list organisations of the platform (org users → 403) |
| `POST /organisations` | platform super user | create an organisation |
| `GET /organisations/{organisationId}` | platform member, or the org user themselves | org details |
| `PATCH /organisations/{organisationId}` | platform super user | update name / description / settings |
| `DELETE /organisations/{organisationId}` | platform super user | delete org (users, roles, keys, tokens cascade) |

> ⚠️ **External clients never send `organisationId`.** The numeric id is a
> platform-internal detail resolved automatically from `X-Client-Id`.

### Organisation auth — under the project base URL

| Method & path | Auth | Description |
|---|---|---|
| `POST /auth/register` | public (`X-Client-Id` required for external apps) | creates an org user (password rules enforced), returns org tokens |
| `POST /auth/login` | public (`X-Client-Id` required for external apps) | `{identifier, password}` → org tokens |
| `POST /auth/refresh` | public | rotate the org refresh token |
| `POST /auth/logout` | public | revoke the org refresh token (204) |

> **External clients** identify the organisation via `X-Client-Id` — no
> `organisationId` is needed or should be sent in the request body. The numeric
> `organisationId` is a platform-internal detail. See
> [docs/CLIENT_API.md](docs/CLIENT_API.md) for the full external API guide.
>
> **Platform console** (internal): the Next.js web app sends `organisationId`
> in the login body when no client is present. This path is CORS-locked to the
> frontend origin and is not part of the external API.

### Organisation RBAC — under `/organisations/{organisationId}`

**External clients** call these endpoints without `{organisationId}` in the path
(`X-Client-Id` resolves the org automatically). **Platform users** (admin
console) include `{organisationId}` in the path.

| Method & path | Auth | Description |
|---|---|---|
| `GET /users` (`?status=&search=`) | member, or org user with `ORGANISATION_USER_READ` | org user directory, including accounts marked for deletion |
| `GET /users/me` | org user of the org | own profile (no permission needed; platform users → 403) |
| `POST /users/me/delete-code` | org user of the org | email/SMS code for self-delete re-authentication |
| `DELETE /users/me` | org user of the org | mark own account for deletion — requires `password` or `verificationCode` |
| `POST /users` | super user, or org user with `..._CREATE` | create user (`password` optional → no auth until set) |
| `GET /users/{userId}` | member, or org user with `..._READ` | one org user |
| `PATCH /users/{userId}` | super user, or org user with `..._UPDATE` | update profile / set or clear password / roles; `enabled: true` restores a deleted account |
| `POST /users/{userId}/restore` | super user, or org user with `..._UPDATE` | undo a soft delete (clears `deleted_at`, allows sign-in again) |
| `DELETE /users/{userId}` | super user, or org user with `..._DELETE` | mark org user for deletion |
| `GET /roles`, `POST /roles` | member / super user (writes) | list / create roles with permissions |
| `GET/PATCH/DELETE /roles/{roleId}` | member / super user (writes) | role CRUD |
| `GET /auth-config` | member, or org user | org auth settings + password rules |
| `PATCH /auth-config` | platform super user | change auth type + password rules |
| `GET /session-settings` | member, or org user | org session settings (token TTLs, session limit) |
| `PATCH /session-settings` | platform super user | change access/refresh TTLs + max sessions |
| `GET /keys` | **public** | organisation's public RSA keys (for other services to verify tokens) |
| `POST /keys/rotate` | platform super user | retire active key, generate a new one (old tokens keep verifying) |

### Actuator (management port 8081)

`GET /actuator/health` (+ `/liveness`, `/readiness`), `GET /actuator/info` — open,
no token, for monitoring probes (served on the main port as subpaths).

## Access control

**Defense in depth:** URL rules in `SecurityConfig` + `@PreAuthorize` on methods +
service-level checks (`PlatformAccess`, `OrganisationAccess`) all enforce the same
policy. A request is authorized only if it passes every layer.

**Platform level** — platform tokens name the account only; the role comes from the
account's membership of the platform in the path, read from the DB on every request.
URL rules require `SUPER_USER` for writes.

**Organisation level** — permissions are fixed in the app
(`ORGANISATION_USER_READ/CREATE/UPDATE/DELETE`); roles group them; users get roles,
never direct permissions. A role may have zero permissions. Enforcement matrix:

| Org endpoint | Platform member | Platform super user | Org user |
|---|---|---|---|
| `GET .../organisations` (list) | ✅ | ✅ | ❌ 403 |
| `GET .../organisations/{org}` | ✅ | ✅ | ✅ own org only; other org → 403 |
| `POST/PATCH/DELETE .../organisations` | ❌ | ✅ | ❌ |
| `GET .../users`, `.../users/{id}`, `.../roles` | ✅ | ✅ | needs `..._READ` |
| `POST .../users` | ❌ | ✅ | needs `..._CREATE` |
| `PATCH .../users/{id}` | ❌ | ✅ | needs `..._UPDATE` |
| `POST .../users/{id}/restore` | ❌ | ✅ | needs `..._UPDATE` |
| `DELETE .../users/{id}` | ❌ | ✅ | needs `..._DELETE` |
| `GET .../users/me` | ❌ | ❌ | ✅ always |
| `POST .../users/me/delete-code`, `DELETE .../users/me` | ❌ | ❌ | ✅ own account only; delete requires re-authentication |
| `GET .../auth-config`, `.../session-settings` | ✅ | ✅ | ✅ org user of the org |
| `PATCH .../auth-config`, `.../session-settings`, `POST .../keys/rotate` | ❌ | ✅ | ❌ |

## Tokens

**Access token.** Platform (15 min, fixed): HS256-signed with `sub` = user id, plus
`email`, `role`, `platformId`, `platformSlug`, `type: access`. Org: RS256-signed
with the **organisation's own keypair**, `kid` in the JOSE header, claims:

```json
{ "sub": "6", "iss": "nexxauth", "orgId": 3, "orgSlug": "rbac-corp",
  "roles": ["manager"], "type": "org-access", "iat": ..., "exp": ... }
```

Only **roles** are in the token — permissions are an internal nexxauth concept
(users never hold permissions directly, only via roles) and are **never exposed**
in the token. The roles are a **snapshot at issue time** (drift window = token
lifetime); every request re-validates user + org against the DB and resolves the
user's effective permissions from their roles server-side, so disabling a user
kills their tokens immediately and role changes take effect on the next request.

**Org token lifetimes are per-organisation** — the access TTL (default 15 min),
refresh TTL (default 7 days) and the concurrent-session limit come from the org's
`session-settings` row and are applied at issue time (register / login / refresh).

**Refresh token (rotating).** Opaque random value stored hashed (SHA-256) in the
DB; the platform lifetime is 7 days, the org lifetime comes from the org's
`session-settings`. Every refresh revokes the presented token and issues a new
one; presenting an already-rotated token is treated as **theft** — the entire
token family is revoked and an audit event is written. Expired/revoked tokens are
purged nightly (03:00). Password changes revoke every outstanding refresh token.
When an org user hits the org's `maxSessionsPerUser`, the oldest sessions are
**evicted** (invalidated quietly — an evicted token does *not* trip the theft
detector, so a stale device cannot kill the user's newer sessions).

## Account deletion & restore

Deleting an org user (self-service or admin) is a **soft delete**: `deleted_at`
is set, `enabled` is cleared, all refresh tokens are revoked and a signed
`USER_SESSION_REVOKED` webhook is emitted. The account cannot sign in and is
shown as *Marked for deletion* in the console's user directory. A platform
super user (or an org user with `..._UPDATE`) can restore it with
`POST .../users/{id}/restore` or `PATCH .../users/{id} {"enabled": true}`;
either clears `deleted_at` so the user can sign in again. Old sessions stay
revoked — restoring never resurrects a refresh token.

Self-service deletion requires re-authentication: the request body must carry
the user's password or a one-time code from `POST .../users/me/delete-code`
(sent to one of the user's own addresses), so a stolen access token alone
cannot delete an account. The public `POST /auth/delete-account` flow applies
the same proof. Accounts are permanently purged at 03:00, 30 days after the
soft delete; the purge redacts the user's identifiers from audit entries and
verification tokens before removing the row.

## Security & hardening

- **BCrypt** password hashing everywhere (72-byte bound enforced).
- **Rate limiting** (per-IP token buckets, `Retry-After` header) on login, register
  and refresh — platform and org buckets are separate so one cannot exhaust the other.
- **Audit trail** — dedicated `AUDIT` logger emits structured events
  (`event= actor= organisation= ip=`) for register, login success/failure, refresh,
  logout, password change, token reuse (theft) and org key rotation; every event
  carries the request's `requestId`.
- **Unified errors** — every failure (validation, 401/403/404/405/409/413/415/429/500)
  returns the same JSON shape with the `requestId`; internal details never leak.
- **Body-size guard** — request bodies over `app.http.max-body-bytes` (default
  64 KB) are rejected with 413 before they are buffered, so an oversized JSON
  payload cannot be parsed into memory (DoS protection).
- **`X-Request-Id`** — accepted or generated, echoed on the response and placed in
  the MDC for log correlation.
- **Stateless API** — no server-side sessions, CSRF disabled.
- **Client-gated org API (default-deny origins)** — organisation endpoints are
  locked behind clients. A request with `X-Client-Id` follows that client's
  configured CORS origins and access rules. With **no** `X-Client-Id`, an org
  user from a foreign `Origin` is rejected (403) — external browser access
  requires a   client; only the self/server path passes (the admin console as a
  platform user, and the server-side org portal with no `Origin` header). Per-
  client CORS headers come from `ClientCorsFilter` (trusted origins are echoed,
  others get none and are blocked by the browser). Browser preflights never
  carry `X-Client-Id`, so preflight `OPTIONS` are answered from the union of
  all enabled clients' trusted origins — the real request still needs its own
  matching client.

## Observability

- `requestId` in every log line (dev console pattern) and every JSON event (prod ECS).
- Actuator health/liveness/readiness/info on the **main port** (8080) as subpaths,
  probes need no token. Bind to localhost or restrict via network policy in prod.
- Prod logging: one JSON document per line (ECS) to console and a rotating file —
  ready for Elastic/Loki/Datadog-style aggregators.

## Testing

- **101 unit/integration tests** — `./gradlew test` (H2 in PostgreSQL mode; Flyway
  migrations run on the test schema). Includes a **hardening suite** that proves
  every malformed input (broken JSON, wrong types, invalid enums, out-of-range
  values, path type mismatches, null-in-list, oversized bodies) yields a clean
  4xx — never a 500.
- **Redis rate-limit tests** (`@Tag("redis")`) — verify the shared Redis-backed
  bucket store end to end (429 + `Retry-After` over real Redis). Excluded from the
  default run (no Redis needed); run with `./gradlew test -PincludeRedisTests`
  against a running Redis on `localhost:6379` (CI does this against its Redis
  service).
- **167-check live smoke suite** — `scripts/smoke-test.sh` exercises every flow
  with curl against a running instance and greps the app log for the audit trail:
  ```bash
  BASE=http://localhost:8080 \
    LOG=/tmp/nexxauth.log scripts/smoke-test.sh
  ```
  It expects a fresh app with `login.capacity=5` and `register.capacity=5`
  (e.g. `JAVA_TOOL_OPTIONS='-Dapp.rate-limit.login.capacity=5
  -Dapp.rate-limit.register.capacity=5'`).
- The full suite has been verified **end to end against real PostgreSQL 16**
  (fresh DB, all 7 Flyway migrations, 167/167 checks, plus restart-persistence
  checks). Note: two Postgres-only issues were caught this way — a lazy config
  insert inside a read-only transaction (fixed) and an org `auth-config` GET on an
  org without a config row; both had been tolerated by H2.

## CI/CD

GitHub Actions (`.github/workflows/ci.yml`) runs on every push to `main` and every
pull request:

- **Backend** — `./gradlew test` (H2) and `./gradlew build`.
- **Web** — `bun run lint` and `bun run build`.
- **End-to-end** — Playwright (`bun run test:e2e`) against the real backend on
  PostgreSQL 16 + Redis 7 services. The e2e backend runs with
  `app.rate-limit.store=redis`, so the shared Redis rate-limit path is exercised
  in CI alongside the tagged Redis integration tests (run via
  `-PincludeRedisTests`).

**Dependabot** (`.github/dependabot.yml`) opens weekly update PRs for Gradle
dependencies, web (npm/Bun) dependencies, and the GitHub Actions themselves,
keeping the dependency set (and the CVE surface) current.

## Versioning

Semantic versioning (`MAJOR.MINOR.PATCH`), tracked in `build.gradle`:

- **MAJOR** — breaking API or behaviour changes (endpoint contract, token format,
  auth semantics). A new major requires migrating clients.
- **MINOR** — backwards-compatible features and additions.
- **PATCH** — backwards-compatible bug fixes.

Current: **1.0.0** (first release). Release versions are tagged in git
(`v1.0.0`, `v1.1.0`, …). Pre-release builds use a `-SNAPSHOT` suffix (e.g.
`1.1.0-SNAPSHOT`) while in development and drop it at release. The build version
flows into `/actuator/info` (`info.app.version`) and the prod ECS log service
version, so running instances report the exact build they came from.

## Flow documentation

Step-by-step walkthroughs of every flow — register, login, refresh, logout,
password change, token issuance, enforcement, key rotation, error handling, rate
limiting, auditing — are in **[docs/FLOWS.md](docs/FLOWS.md)**.

For external apps: how to authenticate to the organisation API, verify
organisation tokens offline with the public key, extract roles, and refresh
sessions — see **[docs/CLIENT_API.md](docs/CLIENT_API.md)**.
