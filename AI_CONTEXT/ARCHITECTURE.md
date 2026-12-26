# ARCHITECTURE.md — Nexxauth

## 1. Backend Request Pipeline
```text
HTTP Request
  → RequestIdFilter             (X-Request-Id → MDC + response echo)
  → RateLimitFilter             (Bucket4j per-IP on POST /auth/login|register|refresh, /system/sign-in|setup; 429 + Retry-After)
  → SystemJwtAuthenticationFilter (only /system/**; owner token, DB re-check of enabled + password version)
  → OrgJwtAuthenticationFilter  (only /*/organisations/...; RS256 via per-org kid, DB user/roles re-check)
  → JwtAuthenticationFilter     (HS256 platform token, DB account + platform membership ROLE_* re-check)
  → SecurityConfig              (URL authorization)
  → Controller @PreAuthorize    (org permission checks)
  → Service (tx + re-checks) → Repository → PostgreSQL (Flyway)
```

## 2. Three Isolated Auth Stacks
- **Platform**: `/auth/*`, global email identifier, HS256 shared secret, `SUPER_USER` / `READ_ONLY` membership per platform, fixed password policy (8–72) & TTLs (15m / 7d). Platform tokens act as admin on org routes.
- **Organisation**: `/*/organisations/{slug}/auth/*`, org-scoped identifier (username/email/phone), per-org RS256 keypair (`kid`, rotatable), org roles→permissions, per-org `auth-config` & `session-settings`, separate `org-*` rate-limit buckets. Org tokens are **always 401** on platform routes.
- **System owner** (`security/system/`, `service/system/`): above every platform; never registers. Created at startup from `NEXXAUTH_SYSTEM_OWNER_EMAIL` with no password; the log shows a one-time `/system/setup#token=` link (SHA-256 stored, 24h). `/system/**` only, own derived HS256 key + `aud`/`type`/`pv` claims, 30-min token, no refresh; platform/client filters skip `/system/`, and an owner token is 401 everywhere else. Forgotten password: `NEXXAUTH_SYSTEM_OWNER_RESET_AT` (past UTC time) clears a password set before it at startup and logs a new link; no email reset. Every owner change is written to the affected platform's audit log.
- Platform and organisation stacks use rotating refresh tokens with reuse/theft detection.
- **Service switches** (`PlatformServicePolicy`): the owner turns NEXXNOTIFY/NEXXPAY on or off per platform and allows NexxNotify channels; platforms switch allowed channels (`/{slug}/services`). No row = on. Enforced in `NexxnotifyClient.sendForOrganisation` and `PaymentService.create`. NexxNotify's global providers/channels are owner-only (`NexxnotifyAdminApi`, `/system/services/nexxnotify`).

## 3. NexxNotify Integration (`docs/NEXXNOTIFY_DELIVERY_STATUS.md`)
- Push: `POST /integrations/nexxnotify/delivery-status` updates `NotificationDelivery` (`SENT` → `DELIVERED` | `FAILED`).
- Pull safety net: polls `GET /sends/{id}` on `../nexxnotify` for `SENT` records (1m, 2m, 5m, 15m, 30m, hourly, 3h up to 24h).
- Never expose raw provider names or provider error text to tenants; map to `invalid_recipient`, `blocked`, `expired`, `undeliverable`.

## 4. Console Setup Journeys & Onboarding Wizard (`web/`)
- **Owner journey** (`lib/setup-journey.ts`, `OwnerProgress`): `/register` → `/start` → `/console/onboarding/{slug}` (Services step when platform has no org: NexxNotify/NexxPay, `?step=organisation` marks done) → Organisation wizard.
- **Invitee journey** (`InviteeProgress`): `/invite/{token}` → `/register` or `/login?next=/invite/...` → Join → `/console/welcome`.
- **Progress model**: Persisted on organisation as `onboardingStep` (`1..7` active step, `8` complete, `null` not started; validated 1–8 in `lib/validation.ts`). Wizard advances locally first, then PATCHes best-effort and invalidates queries so a failed save never blocks the wizard.
- **Wizard steps** (`app/console/onboarding/[platformSlug]/page.tsx`):
  1. Organisation (name, `SlugField`, description)
  2. Identifiers (`*Required` / `*CanLogin`, >= 1 login-enabled)
  3. User fields (system identifiers + custom `STRING|NUMBER|BOOLEAN|DATE|EMAIL|LINK`)
  4. Authentication (password policy via `auth-config`)
  5. Sessions (access/refresh TTLs + `maxSessionsPerUser` via `session-settings`)
  6. Client (`WEB|ANDROID|IOS|SERVER`, one-time secret display)
  7. Keys & integration (client id, issuer/API base with `typeof window !== "undefined"` SSR guard, public `GET .../keys` URL, `OrgServicesSummary`; "Open {org}" → step 8 → `/console/organisations/{slug}`).
- **`OnboardingGate`** (`components/layout/onboarding-gate.tsx`, mounted in `app/console/layout.tsx` inside `RequirePlatformAuth`):
  - Dedicated to the **working org** in `/console/organisations/{slug}/...`; platform views and the wizard route itself are never gated.
  - Forces redirect to `/console/onboarding/{platformSlug}?org={slug}` only when `onboardingStep < 8`. Shows spinner while org list loads; renders normally on API error.
- **Which org the wizard sets up** (the wizard's choice, not the gate's): `?org=` param → first org with `onboardingStep < 8` → first org; an org just created in step 1 always wins.

## 5. Console Layout & Theme (`web/`)
- **Shell** (`components/layout/console-shell.tsx`): top bar (logo toggles sidebar, platform switcher, ⌘K search via `lib/console-search.ts`, theme, account), collapsible platform sidebar (`nav-items.tsx`, ⌘B), mobile bottom bar.
- **Two levels, one home per setting**:
  - Platform sidebar: Dashboard (`/console/overview`), Organisations, Platform services (`/console/services/*` — cross-org NexxNotify/NexxPay only; NexxAuth has none here), Platform members, Audit log.
  - Organisation page: flat `?tab=` query param routed via `lib/org-sections.ts` (Overview · NexxAuth: Users, Roles, Fields, Sessions, Keys, Sign-in & security · NexxNotify: Deliveries, Templates · NexxPay: Payments · Clients · Settings: Webhooks, General).
  - Never leave the organisation from inside it (use `orgSectionHref`); `Breadcrumbs` shows hierarchy; phones use Service/Page pickers.
- **System owner console** (`/system`, `app/system/`, `components/system/`): separate shell; the token lives only in an httpOnly SameSite=Strict cookie (`lib/system-session.ts`) and every call goes through `/system/api/*` route handlers (same-origin check on writes). `proxy.ts` gates `/system` pages on the cookie.
- **Theme**: Monochrome tokens in `web/src/app/globals.css` (`success`/`warning`/`destructive` for state only; Inter + Spline Sans Mono). Use CSS tokens, not Tailwind palette colours.

## 6. OpenAPI Type Pipeline
- Backend `OpenApiSnapshotTest` checks `web/openapi.json`; update via `UPDATE_OPENAPI=true ./gradlew test --tests OpenApiSnapshotTest`.
- `cd web && bun run generate:api` generates `web/src/types/generated/openapi.ts` (`bun run typecheck` regenerates automatically).
- Derive frontend types from `Schemas[...]` in `web/src/types/schema.ts`; mark nullable Java record fields `@Nullable` (jspecify).
