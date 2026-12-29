# Client & Token Integration Guide

How external apps talk to the Nexxauth organisation API, how a verifier that
holds the organisation's **public key** can validate a token and read roles,
and how to refresh tokens.

- [1. Concepts](#1-concepts)
- [2. Base URL & conventions](#2-base-url--conventions)
- [3. Client identity](#3-client-identity)
- [4. Organisation authentication](#4-organisation-authentication)
- [5. Accessing the organisation API](#5-accessing-the-organisation-api)
  - [5.1 Endpoint reference](#51-endpoint-reference)
  - [5.2 Default-deny without a client](#52-default-deny-without-a-client)
  - [5.3 CORS for browser apps](#53-cors-for-browser-apps)
- [6. Verifying organisation tokens (public key)](#6-verifying-organisation-tokens-public-key)
- [7. Refreshing tokens](#7-refreshing-tokens)
- [8. Platform (admin) tokens — brief](#8-platform-admin-tokens--brief)
- [9. HTTP statuses & error body](#9-http-statuses--error-body)
- [10. Rate limits](#10-rate-limits)

---

## 1. Concepts

Two distinct audiences talk to the API:

| Audience | Flow | Token type |
|---|---|---|
| **External app / end user** | Uses an **organisation** account | **RS256** JWT signed with the organisation's own RSA key — verifiable offline with a public key |
| **Console / admin** | Platform super-user or read-only member | **HS256** JWT signed with a shared `JWT_SECRET` — not verifiable offline |

This guide is about the organisation side: an app logs a user in through the
organisation auth endpoints, then calls the organisation API with the returned
access token. Any service that holds the organisation's public key can
independently verify that token and read the user's roles without contacting
Nexxauth again.

---

## 2. Base URL & conventions

Your project has a **fixed base URL** — the origin plus the platform segment,
shown copyable on the console dashboards. There is nothing to configure or
substitute: every endpoint in this guide is **relative to that base URL**.

All organisation-facing endpoints (auth, org API, keys) are served directly
under the base URL — no `/api/v1` prefix. The platform-wide admin/console
endpoints (platform auth) live under the same origin at `/auth/*`.

Every request uses JSON (`Content-Type: application/json`).

> **Finding your URL** — the dashboards show your project base copyable, no
> `/api/v1` in sight (Supabase-style): the **platform dashboard** (console →
> Overview) and the **organisation dashboards** (console → organisation →
> Overview, and the org portal profile) all show the same base URL.
>
> That base URL is fixed for your project — every endpoint below is relative to
> it (org auth at `/auth/*`, the org API at
> `/organisations/*`, keys at `/organisations/keys`). With an `X-Client-Id`
> header the organisation is resolved automatically — external clients never
> need to know the numeric id. Platform users include `{organisationId}` in
> the path.
>
> The backend returns the value as `apiBaseUrl`; when neither the backend nor
> the web app knows the public origin, the dashboards omit the row — they never
> show a `/api/v1` URL.

Common headers:

| Header | When | Purpose |
|---|---|---|
| `X-Client-Id` | client calls (browser apps should always send it) | `cli_...` opaque key identifying your app — see [§3](#3-client-identity) |
| `Authorization: Bearer <jwt>` | org API calls after login | the access token (or the client's static token for server clients) |
| `Origin` | browser apps | echoed back by per-client CORS when trusted |
| `X-Request-Id` | optional | echoed on the response for correlating server logs |

All timestamps are ISO-8601. All `exp`/`iat` JWT claims are Unix seconds.

---

## 2a. Two API tracks

The organisation API serves two distinct audiences with **different
authentication models and path conventions**:

| | **External** (client apps) | **Internal** (platform console) |
|---|---|---|
| **Who calls it** | Mobile apps, web apps, server-side services | The platform admin console (Next.js web app) |
| **Auth method** | `X-Client-Id` header + optional org-user JWT | Platform user JWT (HS256) |
| **Organisation in path** | **Never** — resolved automatically from the client | **Always** — `/{slug}/organisations/{organisationId}/…` |
| **Organisation in body** | **Never** — external clients must not send `organisationId` | N/A (path-based) |
| **CORS** | Per-client link-based origins | Locked to the frontend web app origin |

**This guide documents the external track.** External clients identify the
organisations through the `X-Client-Id` header — the numeric `organisationId`
is a platform-internal detail that should **never** appear in external request
bodies or URLs.

---

## 3. Client identity

An external app is registered inside an organisation as a **client**. Each
client has:

- **`clientKey`** — an opaque, non-guessable identifier (`cli_` + ~43 base64url
  chars) that the app sends as the **`X-Client-Id`** header. Shown in the
  console with a copy button.
- **A static token** — only for auth-required clients (`SERVER`, or
  `ANDROID`/`IOS` with authentication enabled). Format `nx_` + ~43 base64url
  chars, sent as `Authorization: Bearer <static token>`. Shown **once** on
  create/rotate; only its SHA-256 hash is stored.

Client types and their access rules:

| Type | Token required? | What it can reach |
|---|---|---|
| `WEB` | never | anonymous: only the org auth endpoints (`login`, `register`, `refresh`, `logout`). With a valid user JWT on the same request, the user proceeds under their own roles |
| `SERVER` | always | the organisation's users (read, create, update, delete) and the user-field list, scoped to the client's organisation |
| `ANDROID` / `IOS` | configurable | auth on → same as `SERVER`; auth off → same as `WEB` |

A static token can never change the organisation's set-up: user-field
definitions, clients, signing keys, roles and auth settings need a platform
super user (`403` for a client token). A leaked token can therefore not hand
itself more access.

A present `X-Client-Id` always wins over a bearer JWT for auth-required clients
(the request is the client's). Requests with an unknown or disabled client key
are rejected (`401 Unknown client` / `403 Client is disabled`).

---

## 4. Organisation authentication

Base path: `POST /auth/...` (relative to your project base URL)

These endpoints are public — a browser app calls them **with** `X-Client-Id` +
`Origin`; a server or script can call them without any headers.

> **Which organisation?** When the request carries an `X-Client-Id` header the
> organisation is identified through the client — the client's organisation is
> authoritative and **no `organisationId` is needed in the body** (any body id
> is ignored). External apps should **never send `organisationId`** — it is a
> platform-internal detail resolved automatically from the client.
>
> ⚠️ **Internal-only note:** the login endpoint accepts an optional
> `organisationId` body field for the **platform console portal flow** (when no
> `X-Client-Id` is present). This is an internal implementation detail —
> external clients must always use `X-Client-Id` and must never send
> `organisationId`.
>
> Without a client header (server-side scripts only), the body's
> `organisationId` is **required**. This path is for platform users and is not
> documented for external consumption.

### 4.1 Register an organisation user

```http
POST /auth/register
X-Client-Id: cli_AbCdEfGhIjKlMnOpQrStUvWxYz1234567890_ab
Content-Type: application/json

{
  "username": "alice",
  "email": "alice@example.com",
  "phone": "+15551234567",
  "password": "correct horse battery staple",
  "firstName": "Alice",
  "lastName": "Example",
  "metadata": { "department": "engineering" }
}
```

`phone` must include the country code (`+250788123456`; spaces and dashes
are fine). Numbers without one are rejected with `400`, and numbers are stored
in E.164 form, so every spelling of a number is the same identifier.
Usernames are stored lowercase and may contain only letters, digits, `-` and
`_` (no spaces, `@`, `+` or dots), so a username can never be mistaken for
an email address or phone number.

`username`, `email` and `phone` are optional identifiers, unique per
organisation. Which ones are **required** on users and which can be used for
**login** is the organisation's sign-in identifier configuration (see the
console or `PATCH /organisations/{organisationId}`) — at
least one identifier must be usable for login, and a user registering must
provide one. `firstName` is required; `lastName` is optional — omit it (or
pass an empty string) for users without a last name. `password` must satisfy
the organisation's password policy (see `auth-config`); when password
authentication is disabled for the organisation a password is not required.

`metadata` is optional. Its keys must be user fields the organisation has
defined (`GET .../user-fields`), and each value is validated/normalized per
that field's type (see §5) — unknown keys or invalid values are a 400.

### 4.2 Login

```http
POST /auth/login
X-Client-Id: cli_AbCdEfGhIjKlMnOpQrStUvWxYz1234567890_ab
Content-Type: application/json

{
  "identifier": "alice",
  "identifierType": "USERNAME",
  "authType": "PASSWORD",
  "password": "correct horse battery staple"
}
```

- `identifier` is the username, email or phone — whichever the organisation has
  enabled for login (plus any login-enabled user-field value).
- `identifierType` (`USERNAME` | `EMAIL` | `PHONE`) says what kind of
  identifier is being sent; when omitted the backend goes by its shape
  (`@` → email, leading `+` → phone, otherwise username) and then tries
  the other enabled identifiers.
- Signing in with a one-time code (`authType: "OTP"`) needs OTP sign-in on
  for the organisation **and** email (or phone) enabled as a sign-in
  identifier; otherwise no code is sent and sign-in is refused.
- After a password check that needs a second step (2FA, or "verify your
  email/phone at next login"), the response has `status: "ACTION_REQUIRED"`, a
  short-lived `actionToken` and a `REQUIRED` step with `codeSent: true`
  (`OTP_NEEDED`, `VERIFY_EMAIL` or `VERIFY_PHONE`). Send the code to `/auth/login` with that token as
  `Authorization: Bearer ...`. That token only completes this step: it does
  not give access to any other endpoint.
- **A code goes back with its token, from the same IP.** Every code a client
  asks for (`/auth/login` with `"authType": "CODE"`, or `/auth/verifications/request`)
  comes back with a short-lived verification token (`actionToken` from login,
  `accessToken` from `/verifications/request`, valid as long as the code).
  Send the code **with that token** and **from the IP that asked for it**;
  otherwise it is refused with `400`, and a wrong IP counts as a failed
  attempt and is logged (`ORG_CODE_IP_MISMATCH`). The token is the
  `Authorization: Bearer` header, or, when that header already carries a
  sign-in (gated or challenge) token, the `verificationToken` body field of
  `/auth/verifications/verify`. The organisation's admins choose the IP
  rule under Sign-in & security › Code IP check (`codeIpBinding` on the auth
  config): same IP, same network (IPv4 /24, IPv6 /64) or off; by default the
  server's setting (`VERIFICATION_IP_BINDING`, same IP unless changed).
  While apps are being updated the operator can set
  `VERIFICATION_CODE_TOKEN=LOG_ONLY`: a code sent to
  `/auth/verifications/verify` without its token is then accepted and logged
  (`ORG_CODE_TOKEN_MISSING`, with the client id), and a wrong token is still
  refused. A sign-in code always needs its token: `/auth/login/code` reads the
  address from it.

  ```http
  POST /auth/login                      → 200 ACTION_REQUIRED, actionToken, step OTP_NEEDED
  {"identifier": "a@x.com", "authType": "CODE"}

  POST /auth/login/code                 → 200 AUTHENTICATED (access + refresh token)
  Authorization: Bearer <actionToken>
  {"code": "123456"}
  ```
- The verification token is only that: it names the address the code went
  to and never authenticates anyone. `/auth/verifications/verify` with it
  verifies the address without signing anyone in (`204`). Codes nobody asked
  for on the user's behalf (sent by an admin, at sign-up, or as a link) are
  not bound and need no token.
- `authType` selects the method: `PASSWORD` (send `password`) or `CODE` (no
  password: a code is sent to the email or phone in `identifier`), the same
  names `/auth/identify` lists. When omitted it is `PASSWORD` if a password is
  sent, otherwise the organisation's default. `/auth/login` only starts a
  sign-in: codes go to `/auth/login/code`. A code is not sent when code
  sign-in is off for that identifier or not allowed for the client (`400`).

#### Know the methods first: `/auth/identify` (optional)

Ask how an identifier can sign in before showing the password field, as
Google does. It only reads; nothing is sent.

```http
POST /auth/identify
X-Client-Id: cli_...
{"identifier": "ada@example.com"}

200 {"identifierType": "EMAIL",
     "methods": [{"type": "PASSWORD", "channel": null},
                 {"type": "CODE", "channel": "EMAIL"}]}
```

- Only what works **now** is listed: the organisation's settings, the
  client's (and the account's roles') allowed methods, whether the channel can
  send, and whether the account has a password. Best first.
- `PASSWORD`: `POST /auth/login` with `identifier` and `password`. Two-step
  sign-in is not shown here: when it is on, that login answers
  `ACTION_REQUIRED` with an `actionToken` and an `OTP_NEEDED` step (the code
  is already sent), finished at `/auth/login/code`.
- `CODE`: `POST /auth/login` with `identifier` and `"authType": "CODE"`;
  the code goes to the email or phone typed, so a username
  never gets `CODE`.
- `methods: []`: this identifier cannot sign in here (for example a phone
  number while phone sign-in is off).
- **It does not reveal who has an account**: an unknown, disabled or deleted
  identifier gets what an account with a password would get. Only an
  account's own choices can differ (no password, a role's allowed methods).
  It is rate limited like `/auth/login` and asks for the CAPTCHA when the
  client requires one.
- Skipping it is fine: `/auth/login` works exactly as before.

#### Send codes to `/auth/login/code`

Every code a sign-in sends, whether passwordless, two-step after a password,
or "verify your email at sign-in", goes back the same way: the code, with the
`actionToken` of the response that sent it.

```http
POST /auth/login/code
X-Client-Id: cli_...
Authorization: Bearer <actionToken>
{"code": "123456"}
```

It answers like `/auth/login`: `AUTHENTICATED`, or `ACTION_REQUIRED` with
the next step. A wrong code is `401` and uses one try; without the token it
is `400`; with an expired one `401` (start the sign-in again). Steps that
wait for such a code point here (`start.path` is `/auth/login/code`). The
address and, after a password, the account come from the token, never from
the body.

**A new code:** `POST /auth/login/code/resend` with the same `Authorization:
Bearer <actionToken>` and no body sends a new code and answers like the
response that sent the first one, with a **new** `actionToken`: send the new
code with the new token (the old code stops working). The usual wait between
two codes applies (`400` "Please wait…"), and it counts against the
send-a-code rate limit.

### 4.3 Response shape (register, login, refresh)

`200 OK` (register: `201 Created`) with an `OrgAuthResponse`:

`status` tells you which of two shapes you got; fields that do not apply are
left out (never sent as `null`).

**`"AUTHENTICATED"`**: the user is signed in.

```json
{
  "status": "AUTHENTICATED",
  "accessToken": "eyJhbGciOiJSUzI1NiIsImtpZCI6IjNmMmE5YzFiN2UwZDRhNmYifQ.eyJzdWIiOiI0MiIsIm9yZ0lkIjo3LCJvcmdTbHVnIjoiYWNtZSIsInJvbGVzIjpbImFkbWluIiwic3VwcG9ydCJdLCJ0eXBlIjoib3JnLWFjY2VzcyIsImlzcyI6Im5leHhhdXRoIiwiaWF0IjoxNzMwMDAwMDAwLCJleHAiOjE3MzAwMDA5MDB9.c2lnbmF0dXJl",
  "refreshToken": "L3V9mqPZQ8uE4fD2hB7xG1kJwN5cR0aT6yM4pS8vX2wA",
  "tokenType": "Bearer",
  "expiresInSeconds": 900,
  "user": {
    "id": 42,
    "firstName": "Alice",
    "lastName": "Example",
    "username": "alice",
    "email": null,
    "phone": "+15551234567",
    "enabled": true,
    "temporaryPassword": false,
    "authTypes": ["PASSWORD"],
    "roles": ["admin"],
    "createdAt": "2026-01-01T00:00:00Z",
    "metadata": { "department": "engineering" }
  },
  "actions": []
}
```

**`"ACTION_REQUIRED"`**: not signed in yet. A step is open (a code to enter,
an address to verify, a temporary password to change); `actions` names it.

```json
{
  "status": "ACTION_REQUIRED",
  "actionToken": "eyJhbGciOiJSUzI1NiIs...",
  "expiresInSeconds": 300,
  "user": { "...": "..." },
  "actions": ["OTP_NEEDED"]
}
```

| Field | Meaning |
|---|---|
| `status` | `AUTHENTICATED` or `ACTION_REQUIRED` |
| `accessToken` | the **RS256 JWT** to send as `Authorization: Bearer …` (validated in [§6](#6-verifying-organisation-tokens-public-key)); only when `AUTHENTICATED` |
| `refreshToken` | **opaque** (not a JWT); single-use; only when `AUTHENTICATED` |
| `actionToken` | only when `ACTION_REQUIRED`: send it as `Authorization: Bearer …` to the endpoint that finishes the step; it opens nothing else |
| `expiresInSeconds` | lifetime of the access token, or of the action token |
| `user.authTypes` | the user's enabled auth methods, e.g. `["PASSWORD"]` — empty when the user has no auth configured |
| `user.deletedAt` | ISO timestamp while the account is soft-deleted; `null` once restored |
| `user.roles` | the role **names** the user holds — never ids, never permissions (permissions are resolved server-side on every request); `user` is left out while a sign-in code was sent before the account is identified |
| `actions` | the names of the pending steps older clients know: `OTP_NEEDED`, `CHANGE_PASSWORD`, `UPDATE_PROFILE`, `VERIFY_EMAIL`, `VERIFY_PHONE`. Prefer `steps` |
| `steps` | what the user should still do, how strongly and how, most pressing first (below) |

#### Steps

Every register, login, refresh and step response carries `steps`:

```json
"steps": [
  {
    "action": "VERIFY_EMAIL",
    "level": "REQUIRED_SOON",
    "reason": "VERIFICATION_REQUIRED",
    "deadline": "2027-02-01T00:00:00Z",
    "target": { "channel": "EMAIL", "addressId": 12, "masked": "a***@acme.com" },
    "codeSent": false,
    "start": { "method": "POST", "path": "/acme/auth/verifications/request" },
    "dismissible": false,
    "message": "Verify your email address a***@acme.com by 1 Feb 2027; after that you will need to before you can sign in."
  },
  {
    "action": "ADD_PHONE",
    "level": "RECOMMENDED",
    "reason": "NEW_SIGN_IN_METHOD",
    "target": { "channel": "SMS", "addressId": null, "masked": null },
    "codeSent": false,
    "start": { "method": "POST", "path": "/acme/organisations/7/users/me/phones" },
    "dismissible": true,
    "message": "Add a phone number so you can sign in with a text message code."
  }
]
```

| `level` | Meaning | What the client does |
|---|---|---|
| `REQUIRED` | no session until it is done: `status` is `ACTION_REQUIRED` | call `start` with the `actionToken`; repeat with each new response |
| `REQUIRED_SOON` | signed in; it becomes `REQUIRED` at `deadline` | show a countdown |
| `RECOMMENDED` | a suggestion | show it; the user may hide it (`dismissible`) |

- `action`: also `ADD_EMAIL` / `ADD_PHONE`, which appear only in `steps`, never
  in `actions` or the token. Ignore actions you do not know.
- `reason`: `SIGN_IN_CODE`, `TEMPORARY_PASSWORD`, `REQUIRED_PROFILE_FIELDS`,
  `VERIFICATION_REQUIRED`, `VERIFICATION_RECOMMENDED`, `ACCOUNT_RECOVERY`,
  `NEW_SIGN_IN_METHOD`.
- `codeSent: true`: a code is already on its way to `target`. Ask for it and
  send it to `start`. A sign-in code goes to `POST /auth/login/code` as
  `{"code": "123456"}` with the `actionToken` as the bearer token.
- `message`: a sentence to show the user as is (English), saying what to do
  and by when. Translate from `action`, `level` and `reason` if you need
  another language.
- `start` paths are absolute. Send the `actionToken` while `ACTION_REQUIRED`,
  otherwise the access token.
- **A verification is only ever required while its channel can send.** If the
  organisation's email or SMS is not set up, the step is left out rather than
  locking the user out. A passing NexxNotify outage does not lift it.

> **Gating.** While a `REQUIRED` step is pending (a temporary password, or a
> required verification past its deadline), the response is `ACTION_REQUIRED`
> with a 5-minute `actionToken` and no refresh token. That token reaches only
> the step's endpoints: `POST /users/me/change-password`, and for a
> verification `GET /users/me` and the caller's own email/phone endpoints.
> Each step endpoint called with it answers with the next `OrgAuthResponse`
> (`/auth/verifications/verify` and `/users/me/change-password` answer `200`
> with it, or `204` when called with an ordinary access token).

Between sign-ins:

| Endpoint | Does |
|---|---|
| `GET /organisations/{id}/users/me/steps` | the user's current steps (the token's `actions` claim is only as fresh as the token) |
| `POST /organisations/{id}/users/me/steps/{action}/dismiss` | hides a `dismissible` step; body `{"days": 1–365}` (default 30). Answers the steps left; `400` for a step that cannot be dismissed |

**Webhooks.** Apps need not wait for the next sign-in to hear about steps. The
organisation's webhook endpoints subscribed to `STEPS` get:

| Event | When | `data` |
|---|---|---|
| `USER_STEP_REQUIRED` | an administrator sets a temporary password or asks for a verification | `userId`, `orgId`, `action`, `level` (`REQUIRED` / `REQUIRED_SOON`), `deadline` |
| `USER_STEP_COMPLETED` | the user changed the temporary password or proved the address | `userId`, `orgId`, `action` |
| `USER_STEP_REMOVED` | an administrator lifted the requirement | `userId`, `orgId`, `action` |
| `USERS_STEP_REQUIRED` / `USERS_STEP_REMOVED` | the organisation started (or stopped) requiring verification of all existing accounts | `orgId`, `action`, `level`, `deadline`, `users` (how many) |

A step that becomes `REQUIRED` when its deadline passes sends no event of its
own: the `deadline` in `USER_STEP_REQUIRED` already says when.

**Two-step sign-in per user.** Where the organisation does not require
two-factor for everyone, a user can turn it on for their own account:
`PUT /organisations/{id}/users/me/two-factor` with
`{"enabled": true, "currentPassword": "..."}` (an access token, not an action
token). It needs password sign-in and a verified email or phone the
organisation can send codes to (`400` otherwise; `401` for a wrong password).
From then on every password sign-in answers `OTP_NEEDED` with a code sent to
that address. `user.twoFactorEnabled` shows it. An administrator can only turn
it off (`PATCH /organisations/{id}/users/{userId}` with
`{"twoFactorEnabled": false}`), for a user who lost that address. Changes are
sent as `USER_TWO_FACTOR_ENABLED` / `USER_TWO_FACTOR_DISABLED` webhooks.

#### Sign-in options

`GET /auth/options` (public, with `X-Client-Id`) says what this client's
sign-in and sign-up offer, so a login screen can build itself rather than
hard-code it. Only what can work right now is offered: a feature whose
channel cannot send is reported off.

```json
{
  "organisationId": 7,
  "identifiers": ["USERNAME", "EMAIL"],
  "passwordLogin": true,
  "codeLogin": true,
  "codeChannels": ["EMAIL"],
  "registration": true,
  "emailVerification": "REQUIRED",
  "phoneVerification": "OFF",
  "passwordReset": true,
  "passwordResetChannels": ["EMAIL"],
  "twoFactor": false,
  "captchaRequired": false,
  "verificationDelivery": "OTP"
}
```

`emailVerification` / `phoneVerification` at sign-up: `REQUIRED` (no session
until verified), `OPTIONAL` (offered as a `RECOMMENDED` step) or `OFF`.

#### Recommended client flow

1. Load `GET /auth/options` and build the login and sign-up screens from it.
2. Optionally ask for the identifier first and `POST /auth/identify`, then
   show only its `methods`.
3. Sign in (`POST /auth/login`) or sign up.
4. While `status` is `ACTION_REQUIRED`, do the first `REQUIRED` step at its
   `start` endpoint with the `actionToken` (a code goes to
   `/auth/login/code`), and continue with the response.
5. Once `AUTHENTICATED`, show `REQUIRED_SOON` steps as a countdown and
   `RECOMMENDED` ones as dismissible prompts. Refresh them with
   `GET /users/me/steps` after the user acts.
6. On your own API, see [§6.7](#67-asking-for-a-step-from-your-api).

### 4.4 Logout

```http
POST /auth/logout
Content-Type: application/json

{ "refreshToken": "<opaque refresh token>" }
```

`204 No Content`. Idempotent; revokes that refresh token.

### 4.5 Delete account

```http
POST /auth/delete-account
X-Client-Id: cli_...
Content-Type: application/json

{ "identifier": "<username/email/phone>", "password": "<password>" }
```

Replace `password` with `verificationCode` + `channel` (`EMAIL` or `SMS`) to
prove ownership with a one-time code instead. This flow requires the same
credential proof as `DELETE /users/me`, so knowing a session token is not
enough. The account is soft-deleted (signed out, sign-in blocked) and
permanently purged after 30 days.

```json
{ "success": true, "message": "Account successfully deleted. Your data will be permanently removed in 30 days." }
```

---

## 5. Accessing the organisation API

Authenticated org API base path:

```
/organisations/...
```

Call it with the **access token** and your **client id**:

```http
GET /organisations/users/me
X-Client-Id: cli_AbCdEfGhIjKlMnOpQrStUvWxYz1234567890_ab
Authorization: Bearer eyJhbGciOiJSUzI1NiIs...
```

> **No `organisationId` in the URL.** When you send `X-Client-Id`, the
> organisation is resolved automatically from the client. The numeric id is a
> platform-internal detail — external apps never need to know or use it.

Access is controlled server-side. Three actor kinds reach the org API, all
scoped to the organisation in the path:

| Actor | Authenticated as | Authority |
|---|---|---|
| **Org user** (browser app) | org-user JWT (`Authorization: Bearer …`) + `X-Client-Id` | their roles' permissions, resolved from the DB on every request |
| **Client** (server app) | static token (`Authorization: Bearer nx_…`) + `X-Client-Id` | `ORG_USER` + **every** organisation permission |
| **Platform user** (console) | platform JWT (HS256) | member reads; `SUPER_USER` writes |

### 5.1 Endpoint reference

**External clients** call these endpoints **without** `{organisationId}` in the
path — the organisation is resolved from the `X-Client-Id` header
(`OrganisationIdFilter` rewrites the URL server-side). **Platform users** (the
admin console) include `{organisationId}` in the path and authenticate with a
platform JWT.

> ⚠️ **Never send `organisationId` in request bodies or URLs.** External
> clients must not include the numeric organisation id in any request. The
> organisation is always resolved from the `X-Client-Id` header.

All paths below are relative to `/organisations/` (external clients) or
`/organisations/{organisationId}/` (platform users). External clients should
always use the shorter form with `X-Client-Id`.
Reads marked *read* are open to platform members (`SUPER_USER`/`READ_ONLY`) and
org users holding the listed permission; writes are `SUPER_USER` (or the listed
org permission). The `/me` endpoints are self-service — any org user may call
them regardless of permissions.

**User responses never include permissions.** A user's `roles` come back as
**role names only** (never role ids); a role's full definition (its
`permissions`, and whether it is `isDefault`) is only visible on the roles
endpoints below.

| Method & path | Purpose | Access |
|---|---|---|
| `GET /organisations` | read the org itself (resolved from client) | org users of the org (no permission) |
| `PATCH /organisations` | update identifier flags etc. | `SUPER_USER` |
| `GET /users` (`?status=&search=`) | list users; `status=deleted` includes accounts marked for deletion and `search` matches name/username/addresses/custom fields | read · `PERM_ORGANISATION_USER_READ` |
| `POST /users` | create a user (optional `temporaryPassword`, `password`) | `SUPER_USER` · `PERM_ORGANISATION_USER_CREATE` |
| `GET /users/me` | own profile | any org user |
| `PATCH /users/me` | update own profile (first/last name, `metadata`) — completes `UPDATE_PROFILE` | any org user |
| `POST /users/me/change-password` | change own password — completes `CHANGE_PASSWORD`; with the sign-in's `actionToken` answers `200` with the next `OrgAuthResponse`, else `204` | any org user |
| `GET /users/me/steps` | own pending steps ([§4.3](#43-response-shape-register-login-refresh)) | any org user |
| `POST /users/me/steps/{action}/dismiss` | hide a recommended step for `days` (default 30) | any org user |
| `POST /users/me/delete-code` | send a re-authentication code to the caller's own email/phone | any org user |
| `DELETE /users/me` | soft-delete own account — body requires `password` or `verificationCode` (+ optional `channel`) | any org user + re-authentication |
| `GET /users/{userId}` | read one user | read · `PERM_ORGANISATION_USER_READ` |
| `PATCH /users/{userId}` | update a user (roles, fields, password reset); `{"enabled": true}` also restores a deleted account | `SUPER_USER` · `PERM_ORGANISATION_USER_UPDATE` |
| `POST /users/{userId}/restore` | undo a soft delete: clears `deleted_at` and allows sign-in again | `SUPER_USER` · `PERM_ORGANISATION_USER_UPDATE` |
| `DELETE /users/{userId}` | mark a user for deletion (30-day grace period) | `SUPER_USER` · `PERM_ORGANISATION_USER_DELETE` |
| `GET /roles` | list roles (each carries its `permissions` + `isDefault`) | read · `PERM_ORGANISATION_USER_READ` |
| `POST /roles` | create a role (`name`, `permissions`, optional `isDefault` — default roles are auto-assigned to new users on register) | `SUPER_USER` |
| `GET /roles/{roleId}` | read one role | read · `PERM_ORGANISATION_USER_READ` |
| `PATCH /roles/{roleId}` | update a role (rename, replace permissions, toggle `isDefault`) | `SUPER_USER` |
| `DELETE /roles/{roleId}` | delete a role | `SUPER_USER` |
| `GET /user-fields` | list custom user fields | read · `PERM_ORGANISATION_USER_FIELD_READ` |
| `POST /user-fields` | define a field (`key`, `fieldType`, `loginEnabled`, `required`) | `SUPER_USER` · `PERM_ORGANISATION_USER_FIELD_CREATE` |
| `PATCH /user-fields/{fieldId}` | update a field | `SUPER_USER` · `PERM_ORGANISATION_USER_FIELD_UPDATE` |
| `DELETE /user-fields/{fieldId}` | delete a field (removes its values) | `SUPER_USER` · `PERM_ORGANISATION_USER_FIELD_DELETE` |
| `GET /auth-config` | password policy | read · any org user |
| `PATCH /auth-config` | update password policy | `SUPER_USER` |
| `GET /session-settings` | token TTLs + max sessions | read · any org user |
| `PATCH /session-settings` | update TTLs + session limit | `SUPER_USER` |
| `GET /clients` | list clients | read · `PERM_ORGANISATION_USER_READ` |
| `POST /clients` | create a client (response carries the `nx_` token once) | `SUPER_USER` |
| `GET /clients/{clientKey}` | read one client (`token` always `null` here) | read · `PERM_ORGANISATION_USER_READ` |
| `PATCH /clients/{clientKey}` | update a client (auth, name) | `SUPER_USER` |
| `DELETE /clients/{clientKey}` | delete a client | `SUPER_USER` |
| `POST /clients/{clientKey}/rotate-token` | issue a new `nx_` token (shown once) | `SUPER_USER` |
| `GET /keys` | **public** — verification keys (`kid` + DER SPKI public key) | no auth |
| `POST /keys/rotate` | retire the active key, provision a new one (tokens it signed keep verifying until they expire) | `SUPER_USER` |
| `POST /keys/{kid}/revoke` | **compromise response**: tokens signed with the key stop verifying at once (within a minute on every instance) and it leaves `GET /keys`; revoking the active key provisions a new one. Signed-in users get new access tokens on their next refresh | `SUPER_USER` |

### 5.2 Default-deny without a client

External browser access to an organisation's API **requires a client**: if a
request carries an org-user JWT and a foreign `Origin` but **no** `X-Client-Id`,
it is rejected with `403 Organisation access from a foreign origin requires a
client id`. The same-origin/server path passes through — the admin console (a
platform user) and server-side callers (no `Origin` header, e.g. curl) are
never blocked.

### 5.3 CORS for browser apps

A browser app must send both `Origin` and `X-Client-Id`, and the `Origin` must
be in that client's configured links (see the client in the console under
**Link management**). Only then are CORS headers echoed.

Each link controls CORS and source restrictions independently:
- **Allow CORS** — when enabled, the origin is echoed on responses with proper
  CORS headers. When disabled, the browser blocks cross-origin requests.
- **Limit source** — when enabled alongside Allow CORS, only requests from
  this specific origin are allowed through. Other origins are rejected with
  `403 Origin not allowed by source restriction`.

Unknown `X-Client-Id` → `401 Unknown client`; disabled client → `403 Client is
disabled`; a no-auth client (e.g. `WEB`) reaching anything beyond the org auth
endpoints (`login`, `register`, `refresh`, `logout`) without a user JWT → `403
This client type can only access the organisation auth endpoints`.

Preflight `OPTIONS` requests are special: browsers strip custom headers from
them, so they cannot carry `X-Client-Id`. A preflight is therefore answered
whenever **any** enabled client link trusts the `Origin`. The real request that
follows still needs its own `X-Client-Id`, and that client's links must
contain the `Origin` — so configuring a link on a client is exactly what
lets that origin's browser app call the API.

---

## 6. Verifying organisation tokens (public key)

Organisation tokens are **RS256** JWTs signed with the organisation's private
RSA-2048 key. The private key never leaves the server, but the public key is
served openly so any service can verify.

### 6.1 Fetch the public keys

```http
GET /organisations/keys
X-Client-Id: cli_AbCdEfGhIjKlMnOpQrStUvWxYz1234567890_ab
```

Public — no authentication needed. Returns an array ordered oldest → newest:

```json
[
  {
    "kid": "3f2a9c1b7e0d4a6f",
    "publicKey": "MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEA…",
    "active": true
  },
  {
    "kid": "9d1e8f2a3b4c5d6e",
    "publicKey": "MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEA…",
    "active": false
  }
]
```

- `kid` — 16-hex key id; matches the JOSE `kid` header.
- `publicKey` — **standard Base64** of the **DER-encoded X.509
  SubjectPublicKeyInfo (SPKI)**. Wrap it in
  `-----BEGIN PUBLIC KEY-----` / `-----END PUBLIC KEY-----` to hand to most
  libraries.
- `active` — exactly one key is `true` (the signer). Retired keys stay listed so
  tokens signed before a rotation keep verifying until they expire.

**Verification rule:** always read the `kid` from the token's JOSE header, pick
that key from the list, and verify against it. Reject unknown `kid`s.

### 6.2 Token anatomy

Header:

```json
{ "alg": "RS256", "kid": "3f2a9c1b7e0d4a6f" }
```

Payload claims:

| Claim | Type | Meaning |
|---|---|---|
| `sub` | string | organisation user id |
| `orgId` | number | organisation id |
| `orgSlug` | string | organisation slug |
| `roles` | string[] | **role names** the user holds, e.g. `["admin","support"]` |
| `dataHash` | string | opaque UUID that changes on every non-password user mutation — external APIs compare this to detect stale data without hitting the database |
| `type` | string | always `org-access` |
| `aud` | string[] | `["org:<orgId>"]`: the organisation the token was issued for |
| `iss` | string | always `nexxauth` |
| `iat` | number | issued-at (Unix seconds) |
| `exp` | number | expires-at (Unix seconds) |

> **Check the audience.** Every organisation's tokens share the issuer, so a
> service that trusts keys of more than one organisation must also require
> `aud` to be `org:<its organisation id>` (as in the examples below). Without
> that check, a token of one organisation would be accepted by another's app.

> **Permissions are not in the token.** Roles are; permissions are resolved
> server-side from the database on every request and never shipped in the JWT.
> A verifier can authenticate the user and read their roles, but cannot derive
> permission-level authorization offline — that remains Nexxauth's job.

### 6.3 Verify (curl + openssl)

```bash
BASE="<your project base URL from the console>"
TOKEN="<paste org access token>"

# 1. keys are public
curl -s "$BASE/organisations/keys" \
  -H "X-Client-Id: cli_..."

# 2. save the active key as a PEM file
curl -s "$BASE/organisations/keys" \
  -H "X-Client-Id: cli_..." \
  | jq -r '.[] | select(.active == true) | .publicKey' \
  | base64 -d > /tmp/pub.der
openssl pkey -inform DER -pubin -in /tmp/pub.der -out /tmp/pub.pem

# 3. split the JWT and verify the RS256 signature
decode_b64url() { # base64url -> raw bytes (any padding)
  python3 -c "import sys,base64;sys.stdout.buffer.write(base64.urlsafe_b64decode(sys.argv[1]+'='*(-len(sys.argv[1])%4)))" "$1"
}
H=$(printf '%s' "$TOKEN" | cut -d. -f1)
P=$(printf '%s' "$TOKEN" | cut -d. -f2)
S=$(printf '%s' "$TOKEN" | cut -d. -f3)
printf '%s.%s' "$H" "$P" > /tmp/token-data
decode_b64url "$S" > /tmp/token-sig

# signature check -> "Verified OK"
openssl dgst -sha256 -verify /tmp/pub.pem -signature /tmp/token-sig /tmp/token-data

# 4. inspect claims (roles, exp, ...)
decode_b64url "$P" | jq .
```

Always additionally check `exp`, `iss == "nexxauth"`, `aud` contains `org:<your organisation id>` and `type == "org-access"`.

### 6.4 Verify (Node.js)

```js
const jwt = require("jsonwebtoken");

function spkiDerToPem(derB64) {
  const wrapped = derB64.match(/.{1,64}/g).join("\n");
  return `-----BEGIN PUBLIC KEY-----\n${wrapped}\n-----END PUBLIC KEY-----`;
}

async function verifyOrgToken(token) {
  const header = JSON.parse(
    Buffer.from(token.split(".")[0], "base64url").toString("utf8")
  );

  const keys = await fetch(
    `https://your-api-domain.com/organisations/keys`
  ).then((r) => r.json());

  const key = keys.find((k) => k.kid === header.kid);
  if (!key) throw new Error("Unknown key id");

  return jwt.verify(token, spkiDerToPem(key.publicKey), {
    algorithms: ["RS256"],
    issuer: "nexxauth",
    audience: `org:${YOUR_ORGANISATION_ID}`,
  });
}

// => { sub, orgId, orgSlug, roles: ["admin"], type: "org-access", iat, exp }
```

### 6.5 Verify (Python)

```python
import base64
import json
import urllib.request

import jwt

def spki_der_to_pem(der_b64: str) -> str:
    b64 = base64.b64encode(base64.b64decode(der_b64)).decode()
    body = "\n".join(b64[i:i + 64] for i in range(0, len(b64), 64))
    return f"-----BEGIN PUBLIC KEY-----\n{body}\n-----END PUBLIC KEY-----"

def verify_org_token(token: str) -> dict:
    header = json.loads(base64.urlsafe_b64decode(token.split(".")[0] + "=="))
    url = "https://your-api-domain.com/organisations/keys"
    with urllib.request.urlopen(url) as r:
        keys = json.load(r)
    key = next(k for k in keys if k["kid"] == header["kid"])
    return jwt.decode(token, spki_der_to_pem(key["publicKey"]),
                      algorithms=["RS256"], issuer="nexxauth",
                      audience=f"org:{YOUR_ORGANISATION_ID}")
```

### 6.6 Extracting roles

The decoded payload already carries the role names:

```json
{
  "sub": "42",
  "orgId": 7,
  "orgSlug": "acme",
  "roles": ["admin", "support"],
  "dataHash": "a1b2c3d4-...",
  "type": "org-access",
  "aud": ["org:7"],
  "iss": "nexxauth",
  "iat": 1730000000,
  "exp": 1730000900
}
```

Use `roles` for coarse UI gating (e.g. "is the user an admin?"). For
permission-level checks, call the API and let Nexxauth enforce them.

---

### 6.7 Asking for a step from your API

An access token carries `emailVerified`, `phoneVerified` and `actions`. When an
endpoint of yours needs more than a valid token, such as a verified email before
a payment, check the claim and answer with a body the client can act on:

```http
HTTP/1.1 403 Forbidden
Content-Type: application/json

{ "error": "action_required", "actions": ["VERIFY_EMAIL"] }
```

The client then runs the step (`GET /users/me/steps` gives its `start`
endpoint), refreshes the token so the claims are current, and retries. The
claims are only as fresh as the token: after the user verifies, a refresh
gives the new values.

## 7. Refreshing tokens

Refresh tokens are **opaque single-use** strings (≈43 base64url chars), **not
JWTs** — never decode them; treat them as passwords. Store them securely (HTTPonly
cookie or secure storage) and use them to get fresh access tokens.

### 7.1 Refresh

```http
POST /auth/refresh
Content-Type: application/json

{ "refreshToken": "<opaque refresh token from login or a previous refresh>" }
```

Response: a fresh `OrgAuthResponse` — new `accessToken` **and** a new
`refreshToken`. **The presented refresh token is rotated: it becomes invalid the
moment it is used, so only the returned one is valid.** TTLs come from the
organisation's session settings (defaults: access 900 s, refresh 604800 s).

Every refresh answers with the user's `steps` (see [§4.3](#43-response-shape-register-login-refresh)),
so show each `message` to the user:

- **Not blocking** (`REQUIRED_SOON`, `RECOMMENDED`): a new session as usual,
  plus the steps to show ("Verify your email by 1 Feb").
- **Blocking** (a `REQUIRED` step: a temporary password, or a verification
  past its deadline): **no new session.** The answer is `200` with
  `"status": "ACTION_REQUIRED"`, an `actionToken` for the step endpoints and
  the steps, and no `accessToken` or `refreshToken`. The refresh token you sent
  is **not** used up: keep it. Once the user has done the step (with the
  `actionToken`, or by signing in again), it refreshes as before. Logged as
  `ORG_REFRESH_BLOCKED`. (Before, this was a `401` with no explanation.)

```json
{
  "status": "AUTHENTICATED",
  "accessToken": "eyJhbGciOiJSUzI1NiIsImtpZCI6Ii4uLiJ9.eyJzdWIiOiI0MiIsInJvbGVzIjpbImFkbWluIl0sInR5cGUiOiJvcmctYWNjZXNzIiwiaXNzIjoibmV4eGF1dGgiLCJpYXQiOjE3MzAwMDA5MDAsImV4cCI6MTczMDAwMTgwMH0..",
  "refreshToken": "X2kLpQ9cV4mB7nZ1sD8wR3tY6uA0eF5gH2jK9lM4pS8xW",
  "tokenType": "Bearer",
  "expiresInSeconds": 900,
  "user": { "...": "..." },
  "actions": []
}
```

### 7.2 Replay protection (important)

Because every refresh rotates the token, presenting an **already-used** refresh
token is treated as token theft: Nexxauth revokes **every** outstanding refresh
token of that user (all their sessions) and rejects the request. So:

- Never reuse a refresh token.
- A session is not tied to an IP: a refresh from another network works. The
  move is logged (`ORG_REFRESH_IP_CHANGED`, from and to), and the session
  list shows the IP it was last used from.
- If you get an error after a refresh, stop the refresh loop and force a new
  login — the session family was revoked.
- Check `status` on every login and refresh: an `ACTION_REQUIRED` response has no
  `refreshToken` (see [§4.3](#43-response-shape-register-login-refresh)).

### 7.3 Logout

`POST .../auth/logout` with the current refresh token revokes it (`204`).

---

## 8. Platform (admin) tokens — brief

Console/admin tokens come from `POST /auth/login` (or `/register`):

```json
{
  "accessToken": "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.…",
  "refreshToken": "<opaque>",
  "tokenType": "Bearer",
  "expiresInSeconds": 900,
  "user": {
    "role": "SUPER_USER",
    "platform": { "id": 1, "name": "Acme", "slug": "acme" },
    "...": "..."
  }
}
```

These are **HS256** tokens signed with the shared `JWT_SECRET` — **not
verifiable with any public key**; only Nexxauth itself (or a party holding the
secret) can verify them. They carry a single `role` claim
(`SUPER_USER`/`READ_ONLY`) and are meant for the console. Endpoints:
`POST /auth/login`, `POST /auth/refresh`, `POST /auth/logout`.

---

## 9. HTTP statuses & error body

| Status | Meaning |
|---|---|
| `200` / `201` / `204` | OK / created / no content |
| `400` | malformed body, wrong credentials, or a validation failure (`fieldErrors`) |
| `401` | unknown client, invalid/expired token, invalid client token |
| `403` | disabled client, foreign origin without a client id, client type not allowed here |
| `404` | unknown platform/org/client/key |
| `409` | duplicate email/slug/identifier, data-integrity race |
| `429` | rate limited (auth endpoints) — see [§10](#10-rate-limits) |

Every error carries one body:

```json
{
  "timestamp": "2026-08-16T09:00:00Z",
  "status": 401,
  "error": "Unauthorized",
  "message": "Invalid client token",
  "path": "/auth/login",
  "requestId": "7f3a…",
  "fieldErrors": null
}
```

`requestId` lets you reference a request in the server logs. Validation failures
populate `fieldErrors` as `[{ "field": "password", "message": "…" }]`.

---

## 10. Rate limits

Per-client-IP token-bucket limits on the public auth endpoints:

| Endpoint | Capacity | Refill |
|---|---|---|
| login | 5 | 1 / min |
| register | 3 | 1 / min |
| refresh | 10 | 2 / min |
| send a code or link (`/auth/verifications/request`, `/auth/login/code/resend`) | 5 | 2 / min |
| check a code (`/auth/verifications/verify`, `/auth/password-reset/confirm`, `/auth/login/code`, `/auth/delete-account`) — one shared budget | 10 | 5 / min |

Independently of the IP limits, an account is locked for **password**
sign-in for 15 minutes after 10 wrong passwords within 15 minutes. The count
is per account (whichever of its username, email or phone was used) and per
identifier however it is spelled, and it is shared by every Nexxauth
instance. Sign-in with a one-time code and password reset stay open during a
lock, so a stranger guessing passwords cannot lock the owner out; a password
reset also lifts the lock. Console (platform) accounts lock the same way.

Code requests never reveal whether an address has an account: an unknown
address gets the same `200` (nothing is sent to it), and checking a code for
one answers `Invalid or expired code`, like a wrong code.