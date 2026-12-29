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
| `service/notify` | Nexxnotify client, its message templates, sent-notification records |
| `service/webhook` | tenant webhooks: the stored outbox, the dispatcher (retries) and the signed sender |
| `service/payment` | NexxPay: payment methods, payments, the status tracker and status checks |
| `service/scheduling` | `JobLock`: each scheduled job runs on one instance at a time |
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
| `CAVGO_AUTH_WEBHOOK_URL` (or `CAVGO_WEBHOOK_URL`) | — | optional signed lifecycle webhook receiver (e.g. `https://api.gocavgo.com/main/webhooks/nexxauth/events`); tokens are RS256-signed with the org key and carry `aud: org:<id>`. It gets user and step events only for organisations with no endpoint for them (see *Webhooks to tenants*) |
| `SIGNING_KEY_ENCRYPTION_KEY` | derived from `JWT_SECRET` | base64 of 32 bytes; encrypts organisation private signing keys and tenants' own payment credentials in the database |
| `SIGNING_KEY_PREVIOUS_ENCRYPTION_KEYS` | empty | comma-separated older keys still readable during a rotation (see below) |
| `METRICS_SCRAPE_TOKEN` | empty (scrapes refused) | bearer token Prometheus sends to `GET /actuator/prometheus` |
| `API_DOCS_ENABLED` | `true` | serve the OpenAPI description at `GET /v3/api-docs` |
| `RATE_LIMIT_STORE` / `REDIS_URL` / `REDIS_VERIFY_PEER` | `in-memory` / — / `true` | use `redis` with more than one instance; Heroku Redis needs `REDIS_VERIFY_PEER=false` |
| `SECURITY_ALERT_WEBHOOK_URL` | — | Slack/Discord incoming webhook for security alerts (also always logged as `SECURITY_ALERT`) |
| `SERVER_TOMCAT_REMOTEIP_INTERNAL_PROXIES` | private + loopback ranges | proxies whose `X-Forwarded-For` is trusted; set it only if your proxy has a public IP |
| `NEXXPAY_ENABLED` / `NEXXPAY_SANDBOX` | `false` / `true` | offer NexxPay at all; in sandbox payments are simulated and no provider is called. Which methods are offered, and NexxPay's provider keys, are set in the console (System › NexxPay) |
| `NEXXPAY_CURRENCIES` | `RWF` | comma list of allowed currencies |
| `NEXXPAY_MOMO_BASE_URLS` | MTN sandbox, `https://momoapi.momo.africa` (MTN Rwanda live), `https://proxy.momoapi.mtn.com` | the only MTN MoMo API addresses keys may point at (first: sandbox); timeouts `NEXXPAY_MOMO_CONNECT_TIMEOUT_MS` / `NEXXPAY_MOMO_READ_TIMEOUT_MS` (3000 / 15000) |
| `WEBHOOK_DISPATCH_INTERVAL_MS` | `2000` | how often queued webhooks are sent; failures retry for about a day (30 s … 12 h, 9 attempts) |
| `WEBHOOK_DISABLE_AFTER_FAILING` | `3d` | an endpoint whose every delivery has failed for this long is turned off, and the platform's super users are emailed |
| `SCHEDULER_POOL_SIZE` | `4` | threads for scheduled jobs (webhooks, payment status checks, maintenance), so one slow job never holds up the others |
| `NEXXNOTIFY_CALLBACK_SECRET` | empty (off) | shared secret nexxnotify signs delivery reports with; comma-separate two while rotating |
| `NEXXNOTIFY_STATUS_POLLING` | `true` | also poll nexxnotify for reports on notifications still `SENT` |
| `NEXXNOTIFY_TRACKING_WINDOW` | `24h` | how long after sending a notification is still tracked |
| `NEXXNOTIFY_SEND_READ_TIMEOUT_MS` | `3000` | read timeout for sends, shorter than `NEXXNOTIFY_READ_TIMEOUT_MS`: a send holds a database connection while it waits |
| `NEXXNOTIFY_MAX_CONCURRENT_SENDS` | `8` | sends in flight at once; at most half of `DB_POOL_SIZE` or nexxauth refuses to start. Beyond it a request gets a quick 503 instead of waiting |
| `VERIFICATION_IP_BINDING` / `VERIFICATION_CODE_TOKEN` | `EXACT` / `REQUIRED` | default IP rule for requested codes (organisations may choose their own); `LOG_ONLY` accepts a code without its token and logs it, for the switch-over while client apps are updated |
| `NEXXAUTH_PROXY_SECRET` | — | shared with the console (same value there): the console then sends each user's real IP, used for rate limits, lockouts, code IP checks and logs. Unset, console users share the console's IP (a warning is logged hourly) |
| `APP_COUNTRY_HEADER` | — | the one country header your edge sets and overwrites (e.g. `CF-IPCountry`); unset, no country header is trusted |
| `RETENTION_WEBHOOK_DELIVERIES` / `RETENTION_NOTIFICATION_DELIVERIES` | `30d` / `90d` | how long finished webhook deliveries and sent-notification records are kept |
| `NEXXPAY_PENDING_TIMEOUT` / `NEXXPAY_STATUS_CHECK_INTERVAL_MS` | `15m` / `10000` | a payment still pending after the timeout expires; how often pending payments are checked with their provider |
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

The OpenAPI description is served at `GET /v3/api-docs` (JSON) and
`/v3/api-docs.yaml`, without signing in; set `API_DOCS_ENABLED=false` to turn it
off.

All endpoints are at the clean root origin, with no `/api/v1` prefix.
Platform-wide endpoints (`/auth/*`, `/platforms`, `/invitations/*`, `/slug-suggestions`) live at
the origin root; everything else is under your **project base URL** — the origin
plus the platform segment, shown copyable on the dashboards. Paths below are
relative to that base. Errors always use the unified shape:

```json
{ "timestamp": "...", "status": 401, "error": "Unauthorized",
  "message": "Authentication required", "path": "/...", "requestId": "..." }
```

**Lists come in two shapes.** A list that grows with use (users, sessions,
payments, notification deliveries, webhook deliveries, logs) is paged: send
`page` (from 0) and `size` (1–100; larger sizes are cut to 100) and get

```json
{ "content": [ ... ],
  "page": { "number": 0, "size": 20, "totalElements": 134, "totalPages": 7 } }
```

A small, bounded set of settings (roles, user fields, clients, client links,
keys, organisations, members, invitations, payment events, a session's
timeline) is a plain JSON array.

Every other response is a fixed object documented in the OpenAPI description;
fields that do not apply are left out or set to `null`, as documented per field.

### Platform auth — `/auth`

| Method & path | Auth | Description |
|---|---|---|
| `POST /auth/register` | public | creates a console account (no platform yet), returns tokens |
| `POST /auth/login` | public | email + password → tokens; or, with two-step sign-in, `authenticator` (a ticket for the app's code) or `emailVerification` (a ticket for an emailed code) instead |
| `POST /auth/authenticator/verify` | public | `{ticket, code}`: the authenticator app's code or a recovery code (each works once) → tokens; 5 tries per sign-in |
| `POST /auth/refresh` | public | rotates the refresh token, returns fresh tokens |
| `POST /auth/logout` | public | revokes the refresh token (idempotent, 204) |
| `GET /auth/me` | any platform user | own profile, with `platforms` (slug, name, role of each membership) |
| `PATCH /auth/me` | any platform user | update own first/last name, phone |
| `POST /auth/me/password` | any platform user | change own password; revokes all sessions |
| `POST /auth/me/authenticator` | any platform user | `{currentPassword}` → a new authenticator secret and its `otpauth://` URI (QR code); unused until confirmed |
| `POST /auth/me/authenticator/confirm` | any platform user | `{code}`: its first code turns it on → 10 recovery codes, shown once |
| `POST /auth/me/authenticator/recovery-codes` | any platform user | `{currentPassword}` → 10 new recovery codes; the old ones stop working |
| `POST /auth/me/authenticator/remove` | any platform user | `{currentPassword}`: removes it (refused while two-step sign-in is required and email codes cannot be sent) |

An account with an authenticator app signs in with its code; otherwise, with
two-step sign-in on (`PUT /auth/me/two-factor`) or required, with an emailed
code. The system owner can require two-step sign-in for a platform's super
users (`PUT /system/platforms/{slug}/super-user-two-step`, `{"enabled": true}`):
from their next sign-in, those without an app get an emailed code and cannot
turn it off. With no app and no email to send through, their sign-in fails
(503) until NexxNotify can send email. Secrets are sealed with the signing-key
encryption key; recovery codes are kept hashed.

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
| `GET /auth/options` | public | what this client's sign-in and sign-up offer, only what works now |
| `POST /auth/identify` | public | `{identifier}` → how it can sign in now (`PASSWORD`, `CODE` by email/SMS); two-step sign-in shows at login, not here; an unknown identifier gets the answer an account would. Optional |
| `POST /auth/login` | public (`X-Client-Id` required for external apps) | `{identifier, password}`, or `{identifier, "authType": "CODE"}` to send a code → `status: AUTHENTICATED` with tokens, or `ACTION_REQUIRED` with an `actionToken` for the step in `actions` |
| `POST /auth/login/code` | public, `Authorization: Bearer <actionToken>` | `{code}`: every code a sign-in sent (passwordless, two-step, verify-at-sign-in) → like `/auth/login` |
| `POST /auth/login/code/resend` | public, `Authorization: Bearer <actionToken>` | a new code for that sign-in, answered with a new `actionToken` |
| `POST /auth/refresh` | public | rotate the org refresh token |
| `POST /auth/logout` | public | revoke the org refresh token (204) |

Every code and link an organisation sends says what it is for (sign-in,
two-step, email or phone check, password reset, account deletion): NexxAuth
writes the words and sends them as variables of the organisation's NexxNotify
flow (`subject`, `title`, `intro`, `action_html`, `footer`, `message`, `sms`,
`code` or `link`, `expires_minutes`, `organisation`, `purpose`). The default
template is only those placeholders. A flow still on the old one-size text
("Your X verification code is {{code}}") is moved to it at its next send; a
template the organisation edited is kept and can use the same variables.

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
| `GET /users` (`?status=&search=&page=&size=`) | member, or org user with `ORGANISATION_USER_READ` | org user directory, oldest first, a page at a time; `status` is `all` (default), `active`, `deactivated` or `deleted`; `search` matches names, username, any email or phone and custom field values |
| `GET /users/summary` | member, or org user with `ORGANISATION_USER_READ` | counts by state and by unverified email/phone, across the whole organisation |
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
| `GET /sessions` (`?userId=&clientKey=&page=&size=`) | member, or org user | sessions, active first, a page at a time; `clientKey=__none__` for sessions opened without a client |
| `GET /sessions/summary` (`?userId=&clientKey=`) | member, or org user | session, active-session and user counts for the same filters |
| `GET /session-settings` | member, or org user | org session settings (token TTLs, session limit) |
| `PATCH /session-settings` | platform super user | change access/refresh TTLs + max sessions |
| `GET /keys` | **public** | organisation's public RSA keys (for other services to verify tokens) |
| `POST /keys/rotate` | platform super user | retire active key, generate a new one (old tokens keep verifying) |

### NexxPay — payments

NexxPay runs inside nexxauth (Nexxnotify stays a separate service). Three layers
decide whether a tenant can take a payment method: the **system owner** offers it
(console › System › NexxPay, which also holds NexxPay's own provider keys), the **platform** turns it on for its tenants and decides
whether they may bring their own provider keys (BYOK), and the **tenant** turns
it on and picks `MANAGED` (NexxPay's provider account) or `BYOK`. In sandbox mode
the payer's last digits choose the outcome: `0000` declined, `1111` pending then
succeeded at the first status check, `2222` pending until it expires, anything
else succeeded at once.

| Method & path | Auth | Description |
|---|---|---|
| `GET /system/services/nexxpay/config` | system owner | each method: its provider and the keys it needs (`provider.fields`), `offered`, which keys are saved (secrets only as `set`), `ready` |
| `PUT /system/services/nexxpay/methods/{method}` | system owner | `{enabled}`: offer it to platforms (409 if no provider is integrated and not in sandbox) |
| `PUT /system/services/nexxpay/methods/{method}/rates` | system owner | `{providerRateBps, defaultRateBps}`: what the provider charges NexxPay and what platforms pay by default, in basis points (250 = 2.5 %) |
| `GET /system/services/nexxpay/platforms/{slug}/rates`, `PUT .../platforms/{slug}/methods/{method}/rate` | system owner | a platform's own rate per method (`{rateBps}`, null = the default); platforms see it in their config (`rateBps`) and cannot change it |
| `GET /system/services/nexxpay/payments`, `.../payments/summary?groupBy=`, `.../payments/{id}/events` | system owner | every payment on every platform (platform, organisation, method, provider, where the money lands, fee, provider cost, margin, net owed), filterable by platform, organisation, method, provider, status, sink, sandbox, review and days (`from`, `to`, `zone`); totals by DAY, MONTH, PLATFORM, ORGANISATION, METHOD, PROVIDER or SINK per currency |
| `PUT/DELETE /system/services/nexxpay/methods/{method}/keys`, `POST .../keys/test` | system owner | NexxPay's own provider keys (`{credentials: {key: value}}`, only the provider's fields; a blank secret keeps the saved one), or test them with the provider |
| `GET /{slug}/services/nexxpay/config` | member | operator settings + the platform's methods (`offered`, `enabled`, `allowByok`) |
| `PUT /{slug}/services/nexxpay/methods/{method}` | super user | `{enabled, allowByok}`; enabling a method the operator does not offer → 409 |
| `GET .../organisations/{id}/nexxpay/config` | member | the tenant's methods (`available`, `mode`, `credentialsSet`, `ready`) |
| `PUT .../organisations/{id}/nexxpay/methods/{method}` | super user | `{enabled, mode}`; must stay within the platform's choice (409) |
| `PUT/DELETE .../organisations/{id}/nexxpay/methods/{method}/credentials`, `POST .../credentials/test` | super user | set (`{credentials: {key: value}}`, the fields the method's `provider` lists), remove or test BYOK keys — AES-GCM sealed, never returned |
| `POST .../organisations/payments` | the tenant's **SERVER** client with `PAYMENTS`, or super user | `{method, amount, currency, payer, reference, description}`; `Idempotency-Key` header **required from a backend** (a repeat must match method, amount, currency, payer and reference, else 409). **201** final status (SUCCEEDED, or FAILED with its reason), **202** still PENDING, **200** repeat of the same key; `Location` points at the payment |
| `GET .../organisations/payments[?status=&needsReview=true]`, `GET .../payments/{id}` | SERVER client, or member | the tenant's payments, newest first |
| `POST .../payments/{id}/review` `{"note"}` | SERVER client, or super user | clear `needsReview` after a refund or reconciliation |
| `GET .../payments/{id}/events` | SERVER client, or member | the payment's history: each status, its source (`API`, `PROVIDER`, `STATUS_CHECK`, `SYSTEM`) and message |

**Payment status** is `PENDING` until it ends in `SUCCEEDED`, `FAILED` or
`EXPIRED`, which never change again. A failure carries NexxPay's own
`failureCode` (`DECLINED`, `INSUFFICIENT_FUNDS`, `PAYER_INVALID`,
`LIMIT_EXCEEDED`, `EXPIRED`, `METHOD_UNAVAILABLE`, `PROVIDER_ERROR`) and
`failureReason`; nothing in a response names or quotes the provider. To follow
a pending payment, poll it or listen for the webhook (`PAYMENT_SUCCEEDED`,
`PAYMENT_FAILED`, `PAYMENT_EXPIRED`). Payment webhooks go only to the tenant's
own endpoints, never to the deployment-wide receiver other tenants share.

`needsReview: true` (webhook `PAYMENT_NEEDS_REVIEW`) means a provider reported
success after the payment had already failed or expired: money may have moved,
so refund or reconcile it, then clear the flag with `POST .../payments/{id}/review`
and a note (kept in the payment's history; webhook `PAYMENT_REVIEWED`, 409 when
the payment is not flagged). The status itself never changes. A 429 carries
`Retry-After`.

`amount` is in the currency's minor unit (RWF has none). Mobile money needs
`payer` as an international phone number; card payments never take card details.
Only a SERVER client given `PAYMENTS` (or a super user) can create payments, so
a key shipped in an app cannot push payment prompts to people's phones.

### Webhooks to tenants

Events (`USER_SIGNED_IN`, `USER_SESSION_REVOKED`, `USER_NEW_DEVICE`,
`USER_TWO_FACTOR_ENABLED` / `_DISABLED`, the step events `USER_STEP_REQUIRED` /
`_COMPLETED` / `_REMOVED` and `USERS_STEP_REQUIRED` / `_REMOVED` (see
`docs/CLIENT_API.md` §4.3), the `PAYMENT_*` events) are stored in the same transaction as the change they
report, then sent by a background dispatcher, so a receiver outage or a restart
loses nothing and no request waits on a receiver. A failed attempt (non-2xx,
timeout) is retried after 30 s, 2 m, 10 m, 30 m, 1 h, 3 h, 6 h and 12 h, then
marked failed.

**Endpoints.** An organisation has up to **5** endpoints (`GET/POST
.../webhooks/endpoints`, `PATCH/DELETE .../webhooks/endpoints/{id}`), each an
https URL at a public address subscribed to event groups: `USERS` (sign-ins,
sessions, devices, account and two-step changes), `STEPS` (`USER_STEP_*`,
`USERS_STEP_*`), `PAYMENTS` and `NOTIFICATIONS`. A group goes to at most **2**
endpoints, so one event is never posted more than twice; each copy carries the
same event id and body. Each endpoint is sent to in its own order, so a failing
one holds up only its own events. Turning an endpoint off or removing it ends
its pending deliveries (a turned-off endpoint's can be sent again once it is
back on; a removed one's stay in the list as "Removed endpoint"). Only a
platform super user in the console can add, change or remove endpoints; the
organisation's SERVER client given `WEBHOOKS` can read them and send tests.
Migration V61 turned each organisation's former single `webhookUrl` into its
first endpoint, subscribed to every group. User and step events go to the
deployment-wide receiver only when the organisation has no endpoint for them;
payment and notification events never do.

**Failing endpoints.** An endpoint whose every delivery has failed for 3 days
(`WEBHOOK_DISABLE_AFTER_FAILING`) is turned off: its pending deliveries end,
its `disabledReason` says why, and the platform's super users are emailed
(through NexxNotify, when it is set up). While it fails, `failingSince` says
since when. Turning it back on clears both; its failed deliveries can then be
sent again.

**Event catalog.** `GET .../webhooks/events` lists every event: its group,
what it means and its `data` fields (name, type, optional, description), with
the body `version`.

Each request: `POST` with body `{"version", "id", "event", "createdAt", "data"}`
(`version` is 1; it changes only when a body changes incompatibly; new events
and new fields can be added at any time, so ignore what you do not know), headers
`X-Webhook-Id` (the event id, the same on every retry: drop repeats) and
`X-Webhook-Attempt`, and `Authorization: Bearer <token>` signed RS256 with the
organisation's key (check it against the organisation's JWKS). A receiver must
check the token's `type` (`org-webhook`), `aud` (`org:<id>`), `exp` and
**`bodySha256`** (base64url SHA-256 of the raw body bytes): the signature covers
the body only through that hash.

Tenants see their own webhooks at
`GET /{slug}/organisations/{id}/webhooks/deliveries` (newest first, `status`
and `endpointId` filters; each delivery names its `receiver`; the body only on `GET .../deliveries/{deliveryId}`), can send a finished
one again with `POST .../deliveries/{deliveryId}/redeliver` (same event id, a
fresh set of attempts) and check their endpoints with `POST .../webhooks/test` (every endpoint that is on)
or `POST .../webhooks/endpoints/{id}/test` (one)
(a `WEBHOOK_TEST` event; 5 at once per organisation, then 429 with
`Retry-After`). Readable by the organisation's SERVER client with `WEBHOOKS` or
a platform member; redelivery and tests by that client or a super user.
Organisations are sent in parallel and a failing receiver's other deliveries
wait for the next round, so one dead receiver never delays another tenant. A
tenant's receiver is only ever connected to at the public addresses checked as
the connection is made, so a name rebound to an internal address is refused.

### Notification deliveries

Every code or link sent through Nexxnotify on a tenant's behalf is recorded
(never the code itself) with its status: `SENT` (the provider accepted it; many
providers never confirm delivery, so this is often final), `DELIVERED` (the
provider confirmed it) or `FAILED` with a `failureCode` (`SERVICE_UNAVAILABLE`,
`REJECTED`, `NOT_DELIVERED`, `INVALID_RECIPIENT`, `BLOCKED`, `EXPIRED`) and
`failureReason`; `completedAt` is when it became final.

Delivery reports come from nexxnotify, pushed to
`POST /integrations/nexxnotify/delivery-status` (signed with
`NEXXNOTIFY_CALLBACK_SECRET`, HMAC-SHA256 over the body) and polled from its
`GET /sends/{id}` as a fallback for up to `NEXXNOTIFY_TRACKING_WINDOW` (24 h).
A final status never changes again, and a report only applies to the tenant
the send was made for. The tenant's own receiver gets `NOTIFICATION_DELIVERED`
or `NOTIFICATION_FAILED`. What nexxnotify has to implement is in
[docs/NEXXNOTIFY_DELIVERY_STATUS.md](docs/NEXXNOTIFY_DELIVERY_STATUS.md).

At most
`NEXXNOTIFY_MAX_CONCURRENT_SENDS` sends run at once; beyond that a request gets
503 "busy" at once rather than tying up database connections.

| Method & path | Auth | Description |
|---|---|---|
| `GET .../organisations/notifications[?status=&channel=&purpose=&recipient=]` | the tenant's **SERVER** client with `NOTIFICATIONS`, or member | newest first |
| `GET .../organisations/notifications/{id}` | SERVER client, or member | one delivery |

### Actuator (main port)

`GET /actuator/health` (+ `/liveness`, `/readiness`), `GET /actuator/info` — open,
no token, for monitoring probes (served on the main port as subpaths).
`GET /actuator/prometheus` — metrics, scrape token required (see Observability).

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

### Clients and the services they may use

Every app that talks to an organisation is a **client** (`X-Client-Id`). Its
type fixes what it can ever do; its `services` say what it does do:

| Type | Token | May be given | Gets by default |
|---|---|---|---|
| `WEB` | never | nothing | nothing |
| `ANDROID`, `IOS` | optional | nothing | nothing |
| `SERVER` | always | `USERS`, `PAYMENTS`, `NOTIFICATIONS`, `WEBHOOKS` | all but `PAYMENTS` |

- **Every client** reaches the end-user auth endpoints (login, register,
  verification, refresh, logout), shaped by its `allowLogin`, `allowRegister`,
  role and method restrictions. A signed-in user's JWT then acts under that
  user's own roles, whichever client carried it.
- **Services** are calls the client makes *as itself*, with its token:
  `USERS` manages users and reads the user-field schema, `PAYMENTS` creates and
  reads payments, `NOTIFICATIONS` reads delivery records, `WEBHOOKS` reads,
  redelivers and tests webhook deliveries. Anything else needs the console.
- **Why apps get none:** a token shipped in a web page or an app is public once
  released. An app that needs a payment or a user change asks its own backend,
  which calls nexxauth with a SERVER client.
- `PAYMENTS` moves money, so it is opt-in: ask for it on create
  (`"services": [...]`) or later with `PATCH .../clients/{key}` (the list
  replaces the old one; changes apply to the next call). Asking for a service the
  type cannot hold is a 400.
- A good layout: one SERVER client per backend or job, each with only the
  services it needs (e.g. a billing service with `PAYMENTS` only, an admin tool
  with `USERS`), plus one WEB / ANDROID / IOS client per front end. Rotate a
  token with `POST .../clients/{key}/rotate-token`; disable a client to cut it off.
- `GET /{slug}/client-types` lists this table for consoles.
- **Checked on save:** IP lists take literal addresses and ranges only
  (`10.0.0.0/8`, `2001:db8::/32`; no host names, at most 200 entries) and are
  stored in one form; country lists take two-letter codes (plus `XK`, and `T1`
  for Tor). A bad entry is a 400 that names it. SERVER clients take no links
  (origins): a backend never runs in a browser.
- **Effective view:** `GET .../clients/{key}/effective` shows each setting as
  sign-in applies it, with the organisation's session defaults filled in and
  `source` `CLIENT` or `ORGANISATION`.
- **Audit:** every create, change, token rotation, deletion and link change is
  logged with who did it and, for changes, old and new values
  (`services: [USERS, PAYMENTS] -> [USERS]`; lists as `+added -removed`).
  Changes to access (services, token, network, sign-in rules) are `SECURITY`
  events, the rest `CONFIG`.

A service the client lacks answers 403 *"This client may not use PAYMENTS"*.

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

**Back up the keys with the database.** A database backup is useless without
the keys that sealed it. Store `JWT_SECRET`, `SIGNING_KEY_ENCRYPTION_KEY` and
any `SIGNING_KEY_PREVIOUS_ENCRYPTION_KEYS` in a secret manager, apart from the
database backups. When `SIGNING_KEY_ENCRYPTION_KEY` is unset, the key derives
from `JWT_SECRET`, so losing `JWT_SECRET` loses every organisation's private
signing key and every tenant's payment credentials as well as all sessions.
Test a restore against the keys you hold now, not just the backup file.

**Rotating the encryption key.** Secrets at rest are sealed as
`enc:v2:<keyId>:...`, where the key id is a fingerprint of the key. Every
instance must be able to read the new key before any instance writes with it,
so a rotation takes two deploys:

1. Add the new key to `SIGNING_KEY_PREVIOUS_ENCRYPTION_KEYS` and deploy
   everywhere. Nothing changes yet; every instance can now read it.
2. Make it `SIGNING_KEY_ENCRYPTION_KEY` and move the old key into
   `SIGNING_KEY_PREVIOUS_ENCRYPTION_KEYS`, then deploy. At start-up every signing
   key and set of payment credentials is resealed with the new key.
3. Once that deploy is everywhere, remove the old key.

Skipping step 1 in a rolling deploy leaves older instances unable to read what
the new ones reseal: they replace organisations' signing keys and cannot open
tenants' payment credentials until the rollout ends. A key derived from
`JWT_SECRET` stays readable, so moving to a first dedicated key is safe in one
deploy.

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
- Prometheus metrics at `GET /actuator/prometheus`, only with
  `Authorization: Bearer <METRICS_SCRAPE_TOKEN>` (unset: every scrape refused).
  No metric names a tenant:

  | Metric | What to alert on |
  |---|---|
  | `nexxauth_payments_pending`, `nexxauth_payments_pending_oldest_seconds` | payments stuck waiting (oldest well past `NEXXPAY_PENDING_TIMEOUT`) |
  | `nexxauth_payments_needs_review` | late successes someone has to refund or reconcile |
  | `nexxauth_webhooks_queued`, `nexxauth_webhooks_queued_oldest_seconds` | webhook backlog growing or old |
  | `nexxauth_webhooks_attempts_total{outcome=delivered\|retrying\|gave_up}` | receivers failing; `gave_up` means a tenant lost an event |
  | `nexxauth_notifications_finished_total{status,reason}` | failure reasons rising (`SERVICE_UNAVAILABLE`, `REJECTED`, ...) |
  | `nexxauth_notifications_sends_in_flight`, `..._sends_limit`, `..._sends_refused_total` | the send limit full: nexxnotify slow, users get 503 |

  Backlog gauges are counted every 30 s (`app.monitoring.backlog-interval-ms`), so
  a scrape never touches the database.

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
