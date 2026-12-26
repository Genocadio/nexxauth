# ARCHITECTURE.md — Nexxauth

## 1. Backend Request Pipeline
```text
HTTP Request
  → RequestIdFilter             (X-Request-Id → MDC + response echo)
  → RateLimitFilter             (Bucket4j per-IP on POST /auth/login|register|refresh; 429 + Retry-After)
  → OrgJwtAuthenticationFilter  (only /*/organisations/...; RS256 via per-org kid, DB user/roles re-check)
  → JwtAuthenticationFilter     (HS256 platform token, DB account + platform membership ROLE_* re-check)
  → SecurityConfig              (URL authorization)
  → Controller @PreAuthorize    (org permission checks)
  → Service (tx + re-checks) → Repository → PostgreSQL (Flyway)
```

## 2. Two Isolated Auth Stacks
- **Platform**: `/auth/*`, global email identifier, HS256 shared secret, `SUPER_USER` / `READ_ONLY` membership per platform, fixed password policy (8–72) & TTLs (15m / 7d). Platform tokens act as admin on org routes.
- **Organisation**: `/*/organisations/{slug}/auth/*`, org-scoped identifier (username/email/phone), per-org RS256 keypair (`kid`, rotatable), org roles→permissions, per-org `auth-config` & `session-settings`, separate `org-*` rate-limit buckets. Org tokens are **always 401** on platform routes.
- Both stacks use rotating refresh tokens with reuse/theft detection.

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
- **Theme**: Monochrome tokens in `web/src/app/globals.css` (`success`/`warning`/`destructive` for state only; Inter + Spline Sans Mono). Use CSS tokens, not Tailwind palette colours.

## 6. OpenAPI Type Pipeline
- Backend `OpenApiSnapshotTest` checks `web/openapi.json`; update via `UPDATE_OPENAPI=true ./gradlew test --tests OpenApiSnapshotTest`.
- `cd web && bun run generate:api` generates `web/src/types/generated/openapi.ts` (`bun run typecheck` regenerates automatically).
- Derive frontend types from `Schemas[...]` in `web/src/types/schema.ts`; mark nullable Java record fields `@Nullable` (jspecify).
