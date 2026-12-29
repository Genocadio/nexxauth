# Flow Documentation

Step-by-step walkthroughs of how the system actually works — the request pipeline,
every auth flow (platform and organisation), token issuance and enforcement, and the
cross-cutting concerns (rate limiting, errors, audit). All flows are verified live in
`scripts/smoke-test.sh` (186 checks) and in the integration tests (105 tests,
including a hardening suite proving malformed input never reaches a 500).

- [1. Request pipeline (every request)](#1-request-pipeline-every-request)
- [2. Platform sign-up, create and join](#2-platform-sign-up-create-and-join)
- [3. Platform login](#3-platform-login)
- [4. Platform refresh (rotation + theft detection)](#4-platform-refresh-rotation--theft-detection)
- [5. Platform logout & password change](#5-platform-logout--password-change)
- [6. Organisation register](#6-organisation-register)
- [7. Organisation login](#7-organisation-login)
- [8. Organisation refresh & logout](#8-organisation-refresh--logout)
- [9. Issuing a platform access token](#9-issuing-a-platform-access-token)
- [10. Issuing an organisation access token](#10-issuing-an-organisation-access-token)
- [11. Enforcing access on an authenticated request](#11-enforcing-access-on-an-authenticated-request)
- [12. Org key generation & rotation](#12-org-key-generation--rotation)
- [13. Password policy (org auth-config)](#13-password-policy-org-auth-config)
- [14. Session settings (org session-settings)](#14-session-settings-org-session-settings)
- [15. User fields (org user-fields)](#15-user-fields-org-user-fields)
- [16. Org user actions (temporary password & required fields)](#16-org-user-actions-temporary-password--required-fields)
- [17. Error handling](#17-error-handling)
- [18. Rate limiting](#18-rate-limiting)
- [19. Audit trail](#19-audit-trail)
- [20. NexxPay (payments core)](#20-nexxpay-payments-core)

---

## 1. Request pipeline (every request)

Every HTTP request crosses the same filter chain, in order:

```
HTTP request
  │
  ▼
RequestIdFilter         ① accepts/generates X-Request-Id, puts it in the MDC,
                        echoes it on the response
  │
  ▼
RateLimitFilter         ② only for POST /auth/login|register|refresh (platform
                        + org variants): consume a token from the per-IP bucket;
                        429 + Retry-After when empty
  │
  ▼
OrgJwtAuthenticationFilter   ③ only on /*/organisations/... :
                        parse org token (RS256, per-org key via kid), re-validate
                        org user against the DB, load roles + permissions
  │
  ▼
JwtAuthenticationFilter      ④ parse platform token (HS256), re-validate the
                        account against the DB, load ROLE_* from its membership
                        of the platform named by the first path segment
  │
  ▼
SecurityConfig rules   ⑤ URL-level authorization (public auth paths, role rules)
  │
  ▼
Controller → @PreAuthorize   ⑥ method-level checks (org permissions)
  │
  ▼
Service → access checks      ⑦ transaction + membership/permission re-checks
  │
  ▼
Repository → PostgreSQL      ⑧ Flyway-owned schema, JPA
  │
  ▼
MapStruct → unified JSON response / unified ErrorResponse
```

Notes:

- The two JWT filters **never fight**: each skips if the security context is already
  populated, and each ignores tokens it cannot parse (wrong key type) — so an org
  token on a platform route simply stays unauthenticated and the entry point answers
  **401**, while a platform token on an org route authenticates as the admin path.
- The DB re-validation in steps ③/④ is what makes **disabling a user take effect
  immediately**, no matter what the token claims say.
- 401 vs 403: missing/invalid token → 401 (entry point); valid token but missing
  permission → 403 (access denied handler or service `ForbiddenException`).

## 2. Platform sign-up, create and join

Signing up and running a platform are separate steps: an account first, then a
platform it creates or an invitation it accepts.

```
POST /auth/register            { firstName, lastName, email, password, phone? }
POST /platforms                { name, slug? }            (signed in)
POST /{slug}/invitations       { email, role }            (super user)
POST /invitations/preview      { token }                  (public)
POST /invitations/accept       { token }                  (signed in as the invitee)
```

1. **Register** — `register` rate-limit bucket; bean validation (password 8–72,
   app-fixed); email normalized, duplicate → 409; password BCrypt-encoded; audit
   `PLATFORM_REGISTER`; 201 with tokens and `user.platforms: []`.
2. **Create a platform** — same rate-limit bucket. A given slug must be free and not
   a root API path (`auth`, `platforms`, `invitations`, …) else 409; an omitted slug
   is derived from the name and suffixed (`-2`, …) until free. The creator joins as
   `SUPER_USER`; audit `PLATFORM_CREATED`. The slug is **immutable** afterwards.
3. **Invite** — a super user invites an email with a role. A member already → 409;
   an earlier pending invitation for that email is revoked; at most 50 open per
   platform. A random token is returned **once**; only its SHA-256 hash is stored.
   The invitation expires after 7 days; *resend* issues a new token (old link dead),
   *revoke* ends it.
4. **Open the link** — `/invite/{token}` previews the invitation (platform, email,
   role, inviter). Unknown, used, revoked and expired tokens all answer the same
   404, so a link reveals nothing once dead. The page sends no referrer.
5. **Accept / decline** — signed in with the invited email only (else 403); the
   invitation row is locked so one token joins once. Accepting creates the
   membership; audit `PLATFORM_INVITATION_ACCEPTED` / `_DECLINED`. Someone without
   an account signs up with the invited email from the link first.
6. **Clean-up** — every 10 minutes accounts that joined no platform within 60 minutes
   of sign-up and hold no open invitation are deleted (`PLATFORM_ACCOUNTS_PURGED`).
   An account that once joined is kept, even after leaving every platform.

Membership is read per request: changing a role, removing a member or leaving
(`PATCH|DELETE /{slug}/members/...`) applies to the next request. A platform keeps
at least one `SUPER_USER` (409 otherwise).

## 3. Platform login

```
POST /auth/login
{ email, password }
```

1. **Rate limit** — `login` bucket consumed; empty → 429.
2. **AuthService.login** (write tx — a fresh refresh token is persisted):
   - email normalized; unknown email → audit `PLATFORM_LOGIN_FAILURE` + 401.
   - disabled account or wrong password → audit `PLATFORM_LOGIN_FAILURE`
     (and `PLATFORM_DISABLED` when disabled) + 401. Same error for both cases so
     the endpoint never reveals which one failed (no user enumeration).
   - success → audit `PLATFORM_LOGIN_SUCCESS`.
3. **Tokens issued** — access token (HS256) + a new opaque refresh token stored
   hashed in `refresh_tokens` (7-day TTL). Returns 200 with the same shape as
   register.

## 4. Platform refresh (rotation + theft detection)

```
POST /auth/refresh
{ refreshToken }
```

1. **Rate limit** — `refresh` bucket (capacity 10, refill 2/min — higher than
   login because legit clients rotate on every 15-min access expiry).
2. **AuthService.refresh**:
   - `resolveSubject` → `AbstractRefreshTokenService.findUsable`:
     - token hash not found → 401 `Invalid refresh token`.
     - token **already revoked** (i.e. it was rotated before — someone is replaying
       an old token): revoke **every** token of the user (the whole token family) in
       its own `REQUIRES_NEW` transaction so the revocation survives the rollback of
       this rejected request, audit `PLATFORM_TOKEN_REUSE`, then 401.
     - token expired → 401.
   - `rotate` — mark the presented token revoked, issue a new one.
   - audit `PLATFORM_REFRESH`.
3. Returns a fresh access token + the **new** refresh token. The old refresh token
   is now dead; presenting it again triggers family revocation.

The same logic (`AbstractRefreshTokenService`) backs the org refresh flow — defined
once, subclassed for each entity.

**Org session limit** — before issuing a new org session (register/login),
`OrganisationRefreshTokenService.enforceSessionLimit` counts the user's live
sessions; at the org's `maxSessionsPerUser` the **oldest sessions are evicted**
(marked `evicted_at`, not `revoked_at`). Evicted tokens return 401 but — unlike
rotated-token replay — do **not** trigger family-wide theft detection, so a stale
evicted device cannot kill the user's newer sessions. The org's access/refresh
TTLs come from the same `session-settings` row and are applied at issue time.

## 5. Platform logout & password change

**Logout** — `POST /auth/logout { refreshToken }` → 204, idempotent:
- audit attribution first (`findSubjectForAudit` — side-effect-free lookup, so a
  plain logout never trips the theft detector), then revoke the token.
- unknown/already-revoked token still returns 204.

**Change password** — `POST /auth/me/password` (authenticated):
- verify `currentPassword` against the stored BCrypt hash → else 401.
- `revokeAllForUser` — **every outstanding refresh token is revoked**, forcing
  re-authentication on all devices.
- encode + persist the new password, audit `PLATFORM_PASSWORD_CHANGED`, 204.

## 6. Organisation register

```
POST /auth/register
X-Client-Id: cli_...            # when present, its organisation is authoritative

{ username?, email?, phone?, password?, firstName, lastName?, metadata? }
```

1. **Rate limit** — `org-register` bucket (separate from the platform bucket).
2. **Bean validation** — username ≤ 100, email ≤ 255 (must be valid), phone ≤ 30,
   password ≤ 72 (the detailed rules come from the org's auth-config). `firstName`
   is required (≤ 100); `lastName` is optional — omit it or pass an empty string
   for users without one (stored as null).
3. **Organisation identified** — from the `X-Client-Id` client when present
   (the client's organisation is authoritative; no `organisationId` is needed
   or documented for external use).
4. **OrgRegistrationService.register**:
   - org must exist **under this platform** → else 404.
   - **sign-in identifier configuration** — email, username and phone each have
     a `required` and a `canLogin` flag on the org (§6a). Required ones must be
     present (else 400/409); at least **one login-enabled identifier must be
     provided** so the user can actually sign in (else 400).
   - identifiers are normalized before storage + lookup: username trimmed +
     lowercased (`Bob` == `bob`), email trimmed + lowercased, phone stripped of
     separators (`+1 (555) 123-4567` == `+15551234567`). Each is unique per org
     → else 409.
   - **password** — required while password auth is enabled for the org
     (`auth-config.passwordEnabled`), validated by `authConfigService.setPassword`
     (min/max length, 72-byte bound, reuse history) → violation is a 400; the hash
     is encoded, `passwordChangedAt` stamped, `authType` set to `PASSWORD`. When
     password auth is disabled a password is optional (the user gets no auth
     until a method is enabled).
   - user saved with **the organisation's default roles** — every role marked
     `isDefault` on the org is assigned automatically, none when no role is
     marked default (roles are only ever returned on user objects as role
     names; permissions stay server-side). Audit `ORG_REGISTER`. An optional `metadata`
     map is validated and stored (see §15) — keys must be fields the org has
     defined.
5. **Org tokens issued** — access token signed with the org's **active RSA key**
   (created lazily if missing) + rotating refresh token. 201.

## 6a. Sign-in identifier configuration

The org row carries six flags (settable via `PATCH .../organisations/{organisationId}`
and in the onboarding wizard): `emailRequired`, `usernameRequired`,
`phoneRequired`, `emailCanLogin`, `usernameCanLogin`, `phoneCanLogin`. At least
one `*CanLogin` must be true (else 400). The legacy `useEmailAsUsername` switch
still works and maps to these flags. New users must provide every required
identifier; login tries the enabled identifiers in order (username → email →
phone) then login-enabled user fields.

## 7. Organisation login

```
POST /auth/login
X-Client-Id: cli_...            # when present, its organisation is authoritative

{ identifier, identifierType?, authType?, password? }   # authType: PASSWORD | CODE
```

`/auth/login` only starts a sign-in. Every code it leads to (passwordless,
two-step, an address to verify at sign-in) is sent to `POST
/auth/login/code` with the response's `actionToken`; `POST
/auth/login/code/resend` sends a new one. `POST /auth/identify` (optional)
says beforehand which methods an identifier can use.

1. **Rate limit** — `org-login` bucket.
2. **Organisation identified** — from the `X-Client-Id` client when present
   (the client's organisation is authoritative; no `organisationId` needed).
3. **Authentication method** — `authType` (`SignInMethod`: `PASSWORD`,
   `CODE`) selects it; without it, `PASSWORD` when a password is sent, else the
   organisation's default. Whether a method may be used is decided only in
   `SignInMethods` (organisation switch, client and role lists, the account's
   own login method), which options, identify, both sign-ins and registration
   all ask; a new method (passkey) is a new enum value and a new rule there.
   For `PASSWORD` the `password` field is required (else 400).
4. **OrganisationAuthService.passwordLogin** (write tx):
   - **password auth enabled?** — if `auth-config.passwordEnabled` is false,
     every login fails exactly like bad credentials (audit + timing burn + 401).
   - **identifier lookup** — with an explicit `identifierType`
     (`USERNAME`/`EMAIL`/`PHONE`) only that identifier is tried (and only if the
     org has it login-enabled); without one, each enabled identifier is tried in
     order (username → email → phone, all case-insensitive / normalized), then
     each **login-enabled user field** in key order (see §15) → still unknown →
     audit `ORG_LOGIN_FAILURE` + 401.
   - **gate order** (all must pass, any failure = 401 + audit):
     1. the user's `authType == PASSWORD` (a user with no auth configured can
        never log in),
     2. account enabled,
     3. a password hash exists,
     4. password matches,
     5. **not expired** — if the org's `passwordExpirationDays` has passed since
        `passwordChangedAt` → 401 `Password has expired` (forces a password reset;
        existing sessions drain naturally since expiry is only checked at login).
    - success → audit `ORG_LOGIN_SUCCESS`.
5. **Actions computed** — the pending [`OrgUserAction`](#16-org-user-actions-temporary-password--required-fields)
   list is appended to the response. When a **gating** action (CHANGE_PASSWORD) is
   pending the login returns **no refresh token** and a **fixed 5-minute access
   token** (see §16).
6. **Org tokens issued** (§10).

## 8. Organisation refresh & logout

Mirror of the platform flow, on the org endpoints and the org's refresh-token table
(`organisation_refresh_tokens`):

- `POST .../auth/refresh` — rotation + family revocation + `ORG_TOKEN_REUSE` audit.
  **Denied (401) while a gating action is pending**: the user must resolve the
  action and log in again before a session can be refreshed.
- `POST .../auth/logout` — audit first, then revoke; 204 idempotent.
- Both are rate-limited on their own `org-refresh` bucket.

## 9. Issuing a platform access token

`JwtService.generateAccessToken(user)` (HS256, shared `JWT_SECRET`):

```json
// header
{ "alg": "HS256" }
// payload
{ "sub": "12", "iss": "nexxauth", "email": "ada@nexx.io",
  "type": "access", "iat": ..., "exp": ... }     // exp = iat + 15m
```

The token carries no role or platform: one account may belong to several platforms,
and its role on each is read from the database per request.

Issued together with a refresh token (opaque, stored hashed, 7d) — the client keeps
the refresh token to get new access tokens after expiry.

## 10. Issuing an organisation access token

`OrgJwtService.generateAccessToken(user, signingKey)` (RS256, the **org's own**
keypair):

```json
// header — unsigned JOSE, carries the key id
{ "kid": "2f1aa22c5e8f4f10", "alg": "RS256" }
// payload
{ "sub": "6", "iss": "nexxauth", "orgId": 3, "orgSlug": "rbac-corp",
  "roles": ["manager"], "type": "org-access", "iat": ..., "exp": ... }   // exp = iat + org access TTL (default 15m)
```

- The token carries **roles only** — permissions are an internal nexxauth concept
  (a user never holds a permission directly, only via roles) and are resolved
  server-side from the DB on every request, never placed in the token.
- The **15m lifetime comes from the org's `session-settings`** (default 900s, same
  as `app.jwt.access-token-ttl`); the org's refresh-token TTL and concurrent-session
  limit come from the same settings row. Each org can shorten/lengthen these via
  `PATCH .../session-settings`. **Exception:** while a gating action is pending the
  access token is fixed at **5 minutes regardless of the settings** (§16).
- `kid` lets any verifier pick the right public key from `GET .../keys` — including
  keys retired by rotation, so old tokens keep verifying until they expire.
- Verification (`OrgJwtService.parseAccessToken`) requires: key exists for the
  `kid`, RS256 signature valid, issuer matches, and `type == org-access` (a platform
  token can never pass here). The `kid` is read with jjwt's header parser (not a
  hand-rolled JSON scan) and resolved from a **Caffeine cache** keyed by `kid`
  (5 min; unknown kids are cached as misses for 1 min) so verification never hits
  the database and forged `kid`s cannot amplify into per-request lookups.

## 11. Enforcing access on an authenticated request

When a request carries a valid token, access is decided in three layers:

0. **URL rewriting** (`OrganisationIdFilter`) — external clients sending
   `X-Client-Id` can call `/organisations/...` without the numeric id in the
   path. The filter resolves the organisation from the client and rewrites
   the URL to include the id before it reaches the controllers. Platform users
   (console) always include the id in the path and are unaffected.
1. **URL rules** (`SecurityConfig`) — e.g. org paths require *some* authenticated
   token; platform writes require `ROLE_SUPER_USER`; actuator is open.
2. **Method rules** — `@PreAuthorize("hasRole('SUPER_USER')")` /
   `hasAuthority('ORG_USER')` / permission authorities (`PERM_...`).
3. **Service checks** — the authoritative membership tests:
   - `PlatformAccess.requireMember` — the token's `platformId` must be the platform
     in the path; `requireSuperUser` additionally demands the `SUPER_USER` role.
   - `OrganisationAccess` — platform users keep membership semantics (member reads,
     super-user writes); org users must belong to the **path's** organisation and
     hold the specific `Permission` for the operation. Exception: `users/me` and
     the org's own `GET /organisations/{org}` work for the org user **without any
     permission** ("every user can read himself / his own org").
4. **Action gating** (`OrgJwtAuthenticationFilter`) — while a **gating** action is
   pending the filter refuses to authenticate the user on anything but the action
   endpoints, so every other org endpoint answers **401**. Today the only gating
   action is CHANGE_PASSWORD; the only reachable endpoint while it is pending is
   `POST .../users/me/change-password` (§16).

Authorization is re-derived from the **database on every request** (the filter
re-loads the user, roles and permissions from the DB — the token's roles are just
a label; the DB is the source of truth), so permission changes are immediate.

### 11.1 Account deletion & restore

Deletion is always a **soft delete** first. `DELETE .../users/{userId}` (admin)
or `POST /auth/delete-account` / `DELETE .../users/me` (self-service) sets
`deleted_at`, clears `enabled`, revokes every refresh token, emits a signed
`USER_SESSION_REVOKED` webhook with `reason=USER_DELETED`, and writes
`ORG_USER_DELETED`. The identifier stays reserved during the grace period, and
the account appears in `GET .../users?status=deleted` as **Marked for deletion**.

Self-service deletion cannot be authorised by a bearer token alone: the caller
must also re-authenticate with a password or a one-time code sent by
`POST .../users/me/delete-code` to one of their own addresses. The public
`POST /auth/delete-account` flow enforces the same proof, and a client with
`allowLogin=false` is blocked from both paths (the former `delete-account`
restriction was a no-op).

Restore is explicit and idempotent: `POST .../users/{userId}/restore`, or
`PATCH .../users/{userId} {"enabled": true}`, clears `deleted_at` so the user
can sign in again. Restoring does **not** revive revoked sessions. The nightly
03:00 purge removes accounts whose `deleted_at` is older than 30 days; before
deleting the row it replaces the user's identifiers in audit `actor`/`detail`
fields and verification-token identifiers/hashes with pseudonyms, so erasure
also covers data that outlives the user row.

## 12. Org key generation & rotation

- **Lazily created** on first token issuance (`activeKey`): a 2048-bit RSA keypair,
  PEM/DER-encoded, with a random 16-char `kid`, stored in `organisation_signing_keys`.
- **Rotation** (`POST .../keys/rotate`, platform super user):
  1. the org row is locked (PESSIMISTIC_WRITE) so two concurrent rotations cannot
     both insert an active key,
  2. current active key → `active=false` (retired, kept in the table),
  3. a fresh keypair is generated and becomes active,
  4. audit `ORG_KEY_ROTATED`.
- Tokens signed with the retired key **still verify** (their `kid` resolves to the
  archived key) until they expire; only *new* tokens use the new key. Clients that
  cache keys refresh from the public `GET .../keys` endpoint on `kid` misses.

## 13. Password policy (org auth-config)

`GET/PATCH .../organisations/{organisationId}/auth-config` — one row per org,
**created lazily with defaults** on first access (the row is persisted; the GET is a
write transaction on purpose — Postgres rejects inserts in read-only transactions).

| Setting | Default | Meaning |
|---|---|---|
| `authType` | `PASSWORD` | auth method new users get when a password is set (enum = extension point for OTP/SSO/…) |
| `passwordEnabled` | `true` | when false, password auth is disabled for the whole org — login always fails and register no longer requires a password (reserved for the future; the UI keeps password on) |
| `passwordMinLength` / `passwordMaxLength` | `8` / `72` | length bounds (72 is also the bcrypt byte bound) |
| `passwordExpirationDays` | `0` | 0 = never; after N days login → 401 `Password has expired` |
| `passwordHistoryCount` | `0` | 0 = off; N = the last N passwords can't be reused |

Where each rule is enforced:

- **Setting a password** (org register, `POST .../users` with `password`,
  `PATCH .../users/{id}` with `password`): min/max length + byte bound + reuse
  history → violation = 400. The previous hash is pushed into
  `organisation_password_history` (trimmed to the configured depth). An **admin
  password change via `PATCH .../users/{id}`** additionally revokes every
  outstanding refresh token of that user — a reset forces re-authentication on
  all devices (mirror of the platform flow).
- **Temporary / forced change** — `POST .../users` with `temporaryPassword: true`
  (with a password) or `PATCH .../users/{id}` with `temporaryPassword: true`
  mark the password as **temporary** (`temporary_password` on the user): at next
  login the CHANGE_PASSWORD action is returned and the session is gated until
  the user changes the password via `POST .../users/me/change-password` (which
  clears the flag, revokes sessions and audits `ORG_PASSWORD_CHANGED`). Triggering
  the flag on an existing user revokes their sessions immediately (§16).
- **Clearing auth**: `PATCH .../users/{id}` with `"password": ""` → hash, authType
  and change-time are cleared; the user **cannot log in** until a new password is set.
- **Login**: authType must be `PASSWORD`, hash present, not disabled, not expired.

This config **never applies to platform auth** — the platform keeps its own fixed
8–72 rule.

## 14. Session settings (org session-settings)

`GET/PATCH .../organisations/{organisationId}/session-settings` — one row per
org, **created lazily with defaults** (same write-transaction caveat as the
auth-config: the GET persists the row). Defaults match the platform's `app.jwt.*`.

| Setting | Default | Meaning |
|---|---|---|
| `accessTokenTtlSeconds` | `900` (15m) | org access-token lifetime — signed into the token (`exp = iat + TTL`) and reported as `expiresInSeconds` in register/login/refresh responses |
| `refreshTokenTtlSeconds` | `604800` (7d) | org refresh-token lifetime — applied at issue **and** every rotation |
| `maxSessionsPerUser` | `5` | concurrent sessions per org user; overflow evicts the oldest |

Where each setting is enforced:

- **TTLs** — `OrgSessionIssuer` reads the org's settings at issue time
  (sign-in / refresh): the access token is signed with the org TTL and the
  refresh token is created/rotated with the org TTL. Changing the settings only
  affects tokens issued afterwards; existing tokens keep their original `exp`.
- **Session limit** — before issuing a new session (register/login, and on refresh
  after rotation) `OrganisationRefreshTokenService.enforceSessionLimit` counts the
  user's live sessions and, at the cap, **evicts the oldest** (marked `evicted_at`).
  An evicted token returns 401 but does **not** trigger the family-wide theft
  detection that a replayed rotated token does — a stale evicted device cannot
  kill the user's newer sessions. `maxSessionsPerUser = 1` ⇒ every new login
  signs out all previous devices.

Validation: access TTL ≥ 60s, refresh TTL ≥ 300s, sessions 1–100, and refresh TTL
must outlive access TTL (else 400). Access control mirrors `auth-config`: reads for
platform members + org users of the org, writes for platform super users only.
Never applies to platform auth (platform TTLs stay `app.jwt.*`).

## 15. User fields (org user-fields)

`GET/POST .../organisations/{organisationId}/user-fields`,
`PATCH/DELETE .../user-fields/{fieldId}` — org-defined extra attributes stored on
every user and returned under `metadata` on all user objects.

| Field | Meaning |
|---|---|
| `key` | attribute name, unique per org (`^[a-z0-9]+(-[a-z0-9]+)*$`), immutable |
| `fieldType` | `STRING` / `NUMBER` / `BOOLEAN` / `DATE` / `EMAIL` / `LINK` — how values are validated and canonicalized |
| `loginEnabled` | when true, the field's value also works as a login identifier |
| `required` | when true, every user must have a value for this field; users missing it get the UPDATE_PROFILE action at login (§16) |

Values are stored as **canonical strings**: STRING trimmed, NUMBER
`BigDecimal.toPlainString()` so `1.50 == 1.5`, BOOLEAN `true|false`, DATE ISO
`yyyy-MM-dd`, EMAIL trimmed + lowercased, LINK kept as typed (must be an http(s)
URL). On users the values appear as a `metadata` map `{key: value}`; the
`loginEnabled` flag is **config-level only** and is never echoed on the user
objects. Note that metadata is stored **in plaintext** in
`organisation_user_field_values` — do not use fields for secrets; encrypt
sensitive values in the client or add column-level encryption before putting
sensitive data here.

- **Access** — platform members read, platform super users write; org users need
  the matching `ORGANISATION_USER_FIELD_READ/CREATE/UPDATE/DELETE` role
  permission (reads mirror the user endpoints).
- **Setting values** — `POST/PATCH .../users` and `POST .../auth/register` accept
  an optional `metadata` map. Keys must be defined fields (else 400) and values
  are validated/normalized per the field's type (else 400). On PATCH only the
  keys present are touched; a null/blank value removes the key. Values of
  login-enabled fields must be unique per org (409), including after
  normalization. Value writes and field-config changes are serialized per
  organisation (pessimistic row lock), so the uniqueness rules cannot race.
- **Login** — when the identifier is neither the username nor the email, login
  tries each login-enabled field **in key order**, normalizing the identifier
  per the field's type (an unparseable identifier simply misses that field).
  STRING fields match **case-insensitively** (values differing only in case are
  duplicates), so `EMP123` and `emp123` identify the same user.
- **Toggling login** — enabling a field whose existing values are duplicated
  across users is rejected (409); disable login first, deduplicate, re-enable.
- **Type change** is rejected (400) while the field has values (they were stored
  under the old type) — clear the values first. **Deleting a field** removes all
  of its values and stops login-by-field.
- **Audit** — field create/update/delete are logged as
  `ORG_USER_FIELD_CREATED/UPDATED/DELETED` on the `AUDIT` logger.

## 16. Org user actions (temporary password & required fields)

Every org register/login/refresh response carries an **`actions` array** — the
pending things the user must resolve, in a stable order. It is computed by
`OrgUserActions` from the user's `temporary_password` flag and the values of the
org's **required** user fields, and is empty for a fully onboarded user. Each
action is either **gating** (restricts the session) or **advisory**:

| Action | Trigger | Gating? | Effect |
|---|---|---|---|
| `CHANGE_PASSWORD` | `temporary_password = true` | **yes** | access token fixed at **5 minutes**, **no refresh token**, only `POST .../users/me/change-password` reachable until resolved |
| `UPDATE_PROFILE` | a **required** user field has no value for this user | no | advisory — refresh + access tokens unaffected, all endpoints keep working |

**Temporary password flow** — a platform user registers an org user with
`POST .../users` and `temporaryPassword: true` (or triggers it later with
`PATCH .../users/{id}` `temporaryPassword: true`, which also **revokes the user's
sessions**):

1. First login returns `status: "ACTION_REQUIRED"`, `actions: ["CHANGE_PASSWORD"]`,
   an `actionToken` and `expiresInSeconds: 300` (no refresh token) — the 5 minutes
   are a **fixed constant**, independent of the org's session settings.
2. `OrgJwtAuthenticationFilter` refuses to authenticate the user on anything but
   `POST .../users/me/change-password`, so all other org endpoints answer 401.
3. `POST .../users/me/change-password { currentPassword, newPassword }` (the user
   must be authenticated, i.e. hold the short-lived action token):
   - verifies `currentPassword` (401 on mismatch),
   - applies the org's password rules via `authConfigService.setPassword`,
   - clears `temporary_password`,
   - revokes every outstanding refresh token,
   - audits `ORG_PASSWORD_CHANGED`.
4. The next login issues a full session (`actions` empty, refresh token, org TTL).

**Required-field flow** — a field with `required: true` means every user must have
a value. A user missing one logs in with `actions: ["UPDATE_PROFILE"]` but gets the
normal access + refresh tokens (advisory only). They complete the action via
`PATCH .../users/me` (first/last name + `metadata`), after which the action
disappears. A user can hold both actions at once (e.g. a temporary password plus a
missing required field); the gating one still restricts the session.

## 17. Error handling

Two writers, one shape:

- **Inside the MVC layer** — `GlobalExceptionHandler` (`@RestControllerAdvice`)
  maps every exception to the right status:
  - 400 validation (bean validation → `fieldErrors` array, type mismatch, unreadable body)
  - 401/403 from `ApiException` subclasses and security exceptions
  - 404 (unknown routes, missing resources), 405, 406, 415
  - 409 (duplicate email/slug/identifier, data-integrity races)
  - 429 (rate limited)
  - 500 — unexpected exceptions are **logged with the requestId and stack trace**,
    the client only ever sees `"An unexpected error occurred"` (no internals leaked).
- **Outside the MVC layer** (security chain, rate-limit filter) —
  `ErrorResponseWriter` emits the identical JSON, always carrying the MDC `requestId`.

Every response — success or error — includes the `X-Request-Id` header, and every
error body includes the same id, so a failing request is traceable end to end.

## 18. Rate limiting

`RateLimitFilter` (runs before authentication, so brute force is throttled cheaply):

- **Token bucket per (endpoint, client IP)** — Bucket4j backed by Caffeine.
- Endpoints: `login`, `register`, `refresh` — for platform **and** org (`org-login`,
  `org-register`, `org-refresh` are separate buckets, so one auth system can never
  exhaust the other).
- `POST /platforms` draws from the `register` bucket; `/invitations/preview|accept|decline`
  from the verification-check bucket and sending or re-sending an invitation from the
  verification-request bucket, so tokens cannot be guessed and invitations cannot be spammed.
- Exhausted → **429** with a `Retry-After` header and the unified error body.
- Client IP: the request's remote address, which Tomcat resolves from
  `X-Forwarded-For` read from the right, skipping only trusted proxy hops
  (`server.forward-headers-strategy=native`), so a client cannot pick its IP.
- Defaults: login 5/min, register 3/min, refresh 10/2-per-min.
- Payments are limited **per organisation** in `PaymentService` (not per IP, since a
  tenant's backend calls from few addresses): `app.rate-limit.payments`, 60 then 60/min.

## 19. Audit trail

`AuthAuditService` writes to a dedicated `AUDIT` logger (INFO) — structured,
greppable, and correlated with `requestId` via the MDC:

```
AUDIT event=ORG_LOGIN_SUCCESS actor=jane organisation=oa-org ip=127.0.0.1
```

Events: `PLATFORM_*` and `ORG_*` variants of REGISTER, LOGIN_SUCCESS, LOGIN_FAILURE,
REFRESH, LOGOUT, PASSWORD_CHANGED, TOKEN_REUSE (theft — names the attacker's actor),
plus `ORG_KEY_ROTATED` and `PLATFORM_DISABLED`. In production (ECS structured
logging) each line is one JSON document ready for any log aggregator. The audit log
is intentionally side-effect-free — it can never fail or slow down the request path.

## 20. NexxPay (payments core)

Configuration flows down three layers; each can only narrow the one above.

```
system owner (nexxpay_provider_accounts) → offers MOMO, AIRTEL_MONEY, CARD (+ NexxPay's sealed keys)
platform (platform_payment_methods) → enabled? allowByok?
tenant (organisation_payment_methods) → enabled? mode MANAGED | BYOK (+ sealed credentials)
```

A tenant method is **ready** when the operator offers it, the platform enabled it,
the tenant enabled it, and — for BYOK — the platform still allows BYOK and the
tenant's credentials are set. Withdrawing BYOK at the platform stops the tenant's
BYOK payments (409); it never silently falls back to NexxPay's account.

**Creating a payment** (`POST /{slug}/organisations/payments`, SERVER client given `PAYMENTS`):

1. `Idempotency-Key` seen before → the first payment (200), or 409 if the body differs.
2. Per-organisation rate limit, then the method must be ready (409 with the reason).
3. `PaymentTracker.open` saves it `PENDING` with a first event (`API`) and a first
   status check 30 s out, in case the process dies before the provider answers.
4. `PaymentGateway` charges it outside any transaction: the sandbox answers by the
   payer's last digits; live mode routes to the `PaymentProvider` bean for the
   method, or fails it `METHOD_UNAVAILABLE` when none is registered yet.
5. The answer is applied: final → status, failure code, `completedAt`, event
   (`PROVIDER`), webhook; pending → the next status check is scheduled. If the
   provider threw (timeout, outage), the outcome is unknown, so the payment stays
   pending rather than being failed for money that may have moved.
6. `PAYMENT_CREATED` is audited (category `PAYMENTS`). The response is 201 for a
   final status, 202 while pending.

**Settling pending payments.** Providers may call back, or may not. Either way
`PaymentStatusChecker` runs every `app.nexxpay.status-check-interval-ms` (on one
instance at a time, under `JobLock`), takes
pending payments whose `next_check_at` is due, and asks `PaymentProvider.check`
with the credentials the payment was made with. Pending answers back off
(5 s, 10 s, 20 s, 40 s, then every minute); after `app.nexxpay.pending-timeout`
the payment is `EXPIRED`. Only `PaymentTracker` writes a status: a final status
never changes, and the `version` column means two answers for one payment (a
callback and a check, or two instances) cannot both apply. A success that
arrives after the payment ended keeps its final status but sets `needs_review`,
writes a `SUCCEEDED` event saying to refund or reconcile, and queues
`PAYMENT_NEEDS_REVIEW`. Each status change and its webhook are written in one
transaction (`webhook_deliveries`), and `WebhookDispatcher` sends them.

**Provider-neutral answers.** Providers return a `ProviderResult` with NexxPay's
`PaymentFailureCode`; their raw messages stay in logs. The provider reference is
stored for support but never returned to the tenant.

**Providers plug in behind the method.** Tenants and their clients only ever see
`PaymentMethod`, `PaymentStatus` and `PaymentFailureCode`. Each integration is one
`PaymentProvider` bean for one method: it lists the keys it needs
(`PaymentProviderField`: label, secret, default, options, format), and
`ProviderCredentialRules` checks saved keys against that list — so the console
forms, the system owner's keys and a tenant's BYOK keys all follow the provider,
and adding Airtel Money or cards is a new bean, nothing else. A method with no
provider bean can be offered only in sandbox.

**MTN MoMo** (`MtnMomoPaymentProvider`, Collection "request to pay"): the
`X-Reference-Id` UUID is chosen and saved before the call, so a call that timed
out is still found; 202/409 → pending, and `PaymentStatusChecker` polls
`GET requesttopay/{ref}` until SUCCESSFUL/FAILED (MTN's callbacks are unsigned and
not used). MTN's reasons map to NexxPay's failure codes. The API address is a
choice from `NEXXPAY_MOMO_BASE_URLS`, checked again on every call, so keys cannot
point NexxPay elsewhere. MTN's sandbox takes only EUR, so there the amount is sent
as EUR.

**Rates and what is owed.** Rates are basis points (250 = 2.5 %), set only by
the system owner: per method the provider's rate (what MTN charges NexxPay) and a
default platform rate; per platform and method an optional rate of its own.
Platforms see their rate, never set it. A MANAGED payment (money into NexxPay's
account) keeps, from its creation: the rate, the fee, the provider's cost and
its net (amount less the fee) — what NexxPay owes the organisation once it
succeeds. NexxPay's margin is fee less provider cost. BYOK payments land in the
organisation's own account: no fee, nothing owed. The owner's payments view
(System › Payments) adds these up by day, month, platform, organisation, method,
provider or sink, per currency. Paying organisations out is not built yet.

**Keys** (NexxPay's own and BYOK) are AES-GCM sealed with
`SIGNING_KEY_ENCRYPTION_KEY`, bound to `nexxpay:operator:{method}` or
`nexxpay:{organisationId}:{method}`, so a sealed value copied elsewhere does not
open. Responses never return secrets; a blank secret on save keeps the saved one.

**Notification deliveries.** `OrgVerificationCodes.deliver` records every send in
`notification_deliveries` in its own transaction (a failed send rolls the caller
back, and a sent one must stay on record): `SENT`/`DELIVERED` from Nexxnotify's
send results, or `FAILED` with `SERVICE_UNAVAILABLE`, `REJECTED` or
`NOT_DELIVERED`. Nexxnotify's send id is stored so later delivery reports can be
matched; it is never returned. No row is written when no account holds the
address, so the list cannot be used to probe for accounts any more than the
public endpoint can.

**Scheduled jobs** (`MaintenanceSchedule`, `PaymentStatusChecker`,
`WebhookDispatcher`) each take their row in `scheduler_locks` first: one
instance runs a job at a time, and a lock left by a crashed instance expires
after the job's maximum hold time. The nightly job also removes finished webhook
deliveries after 30 days and notification records after 90.

### Webhook deliveries for tenants

A tenant reads its own webhook deliveries (`GET /{slug}/organisations/{id}/webhooks/deliveries`,
`.../deliveries/{deliveryId}` with the exact body), redelivers a finished one
(`POST .../redeliver`: back to `PENDING`, attempts reset, same event id) and
queues a `WEBHOOK_TEST` to its endpoints (`POST .../webhooks/test` to every one
that is on, 409 when there is none; `POST .../webhooks/endpoints/{id}/test` to
one). Another tenant's delivery id answers 404. An event is written once per
endpoint subscribed to its group (at most 5 endpoints, a group to at most 2).
The dispatcher takes up to 200 due deliveries a round, groups them by receiver
(endpoint, or the organisation for the shared receiver) and sends up to 8
receivers at once, each in order; after a failure the rest of that receiver's
deliveries wait for the next round.

### Closing a payment review

A payment flagged `needsReview` (collected after it had ended) stays flagged
until the tenant settles it: `POST .../payments/{id}/review` with a `note` clears
the flag, adds the note to the payment's history and queues `PAYMENT_REVIEWED`.
The status stays what it was. A payment that is not flagged answers 409.

### Notification delivery reports

After a send is recorded `SENT`, nexxauth waits for nexxnotify's report:

1. nexxnotify pushes `POST /integrations/nexxnotify/delivery-status`, signed
   (`X-Nexxnotify-Timestamp`, `X-Nexxnotify-Signature: v1=HMAC-SHA256(secret,
   timestamp.body)`, 5-minute tolerance). The report applies only if its
   `tenant_id` and `channel` match the recorded send; otherwise, and for unknown
   sends, it is acknowledged (204) and dropped.
2. As a fallback, the status checker asks `GET /sends/{id}` after 1, 2, 5, 15 and
   30 minutes, then hourly and every 3 hours, until the report is final or 24 hours
   have passed. A 404 stops the tracking; an outage just tries later.
3. `DELIVERED` or `FAILED` is final: later reports are ignored. The change and the
   tenant's `NOTIFICATION_DELIVERED` / `NOTIFICATION_FAILED` webhook are written
   in one transaction.

The contract nexxnotify implements is in `docs/NEXXNOTIFY_DELIVERY_STATUS.md`.
