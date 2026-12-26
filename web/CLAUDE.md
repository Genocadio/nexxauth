@AGENTS.md

# Setup journeys

Two fixed journeys lead into the console (`lib/setup-journey.ts`); every page
on them shows its place with `OwnerProgress` / `InviteeProgress`
(`components/setup/journey-progress.tsx`):

- **Owner**: Account (`/register`) → Platform (`/start`) → Services
  (`/console/onboarding/{slug}` while the platform has no organisation:
  NexxNotify channels, NexxPay methods; `?step=organisation` marks it done) →
  Organisation (the wizard below).
- **Invitee**: Invitation (`/invite/{token}`) → Account (`/register` or
  `/login` with `next=/invite/…`) → Join → Start (`/console/welcome`: role,
  organisations, nothing to create).

# Organisation onboarding wizard

A fresh platform and every brand-new organisation go through a setup wizard at
`/console/onboarding/[platformSlug]` before the console is usable. It configures
an organisation end to end: identifiers, user fields, auth, sessions, first
client and signing keys.

## Progress model

- Progress is persisted **on the organisation** as `onboardingStep`:
  `1..7` = wizard step, `8` = complete, `null` = not started
  (`types/api.ts`, `types/requests.ts`; validated 1–8 in `lib/validation.ts`).
- The wizard resumes exactly where the user left off — step is derived from the
  org's persisted `onboardingStep` (defaults to 1 when no org exists yet,
  2 when the org was created outside the wizard).

## Entry points

| Trigger | Where | Behaviour |
|---|---|---|
| New platform created | `hooks/use-auth.ts` `useCreatePlatform` (from `/start`, after sign-up) | redirects to `/console/onboarding/{platformSlug}`: the platform's Services step, then step 1 creates the first org |
| Creating an organisation | `components/organisations/organisation-dialog.tsx` | `router.push('/console/onboarding/{platformSlug}?org={slug}')` — resumes at step 2 |
| Active org is incomplete | `components/layout/onboarding-gate.tsx` | forced redirect to `.../onboarding/{platformSlug}?org={slug}` before the page renders |
| Any org incomplete | `app/console/organisations/page.tsx` | "Finish setting up your organisation" banner → wizard (no `?org=` → first incomplete org wins) |

## Onboarding gate

`OnboardingGate` (mounted in `app/console/layout.tsx`, inside
`RequirePlatformAuth`, wrapping the console shell) is **dedicated to the
organisation the user is currently working in** — it is never forced globally:

- The "working" org is the one in the URL (`/console/organisations/{slug}/...`).
  Platform views (organisation list, overview, profile, …) have no active org
  and are **never gated**.
- Only an org with `onboardingStep < 8` forces the wizard; the wizard route
  itself is exempt (it must not redirect to itself); completing step 8 clears
  the gate.
- A spinner is shown while the organisation list loads so the console never
  flashes before the redirect. On an API error the page renders normally (pages
  have their own error/retry state).

## Wizard steps (all in `app/console/onboarding/[platformSlug]/page.tsx`)

1. **Organisation** — create the org (name, slug via `SlugField`, description).
2. **Identifiers** — `*Required` / `*CanLogin` flags for email/username/phone;
   at least one identifier must be login-enabled.
3. **User fields** — shows the system identifiers, then adds custom fields
   (`key`, type `STRING|NUMBER|BOOLEAN|DATE|EMAIL|LINK`, `required`).
4. **Authentication** — password policy (min/max length, expiry days, history
   count) via `auth-config`; other methods are shown as "coming soon".
5. **Sessions** — access/refresh TTLs + `maxSessionsPerUser` via
   `session-settings`.
6. **Client** — create the first client (`WEB|ANDROID|IOS|SERVER`); the client
   id + secret (shown once) are displayed.
7. **Keys & integration** — client id, issuer/API base, the public
   `GET .../keys` URL and the org's services (`OrgServicesSummary`);
   "Open {org}" → step 8.

Step 8 = complete → redirect to `/console/organisations/{org.slug}`.

## Behavioural details

- **Org targeting**: the wizard serves the org from `?org=`, falling back to the
  first org with `onboardingStep < 8`, then the first overall (fresh platform);
  a just-created org (step 1) always wins.
- **Progress persistence** (`advance(next)`): the step advances locally first,
  then the org's `onboardingStep` is PATCHed best-effort and organisation
  queries invalidated — a failed save must never block the wizard.
- **SSR guard** (Step 7): the page is server-rendered, so the API-base fallback
  checks `typeof window !== "undefined"` before using `window.location.origin`.

## Tests

`e2e/organisations.spec.ts` covers: creating an org launches its wizard at
step 2 (`?org=` in the URL), onboarding is dedicated to the working org (platform
views and fully-onboarded orgs are never gated), plus the existing
organisation CRUD flows.

# Console layout

- **Shell** (`components/layout/console-shell.tsx`): top bar (logo toggles the
  sidebar, platform switcher, ⌘K search, theme, account), a collapsible sidebar
  of platform sections (`nav-items.tsx`, ⌘B) and a bottom bar on mobile.
- **Two levels, one home per setting.** The sidebar is the *platform*:
  Dashboard (`/console/overview`, where `/console` lands), Organisations,
  Platform services, Platform members, Audit log.
  Platform services (`/console/services/*`) hold only settings that apply to
  every organisation (NexxNotify channels/providers, NexxPay methods); NexxAuth
  has none there. Everything about one organisation lives on its page.
- **Organisation page**: `?tab=` names one section; `lib/org-sections.ts`
  groups sections by service and is the single source of truth for where a
  page lives: Overview · NexxAuth (Users, Roles, Fields, Sessions with their
  lifetimes, Keys, Sign-in & security) · NexxNotify (Deliveries, Templates) · NexxPay
  (Payments) · Clients · Settings (Webhooks, General/danger zone). Keep `?tab=`
  values flat so existing links keep working.
- **Never leave the organisation from inside it**: links on an organisation's
  page point to its own tabs (`orgSectionHref`), never to platform pages. A
  `Breadcrumbs` trail (Organisations › org › service › page, or Platform
  services › service) shows where you are. Phones get Service/Page pickers
  instead of the tab rows. ⌘K (`lib/console-search.ts`) also finds pages
  inside organisations.
- **Theme**: monochrome tokens in `app/globals.css` (black/white primary, with
  `success`, `warning` and `destructive` for state only); Inter and Spline Sans
  Mono. Use the tokens, not Tailwind palette colours.

# API types

- `openapi.json` is a committed copy of the backend's spec. The backend's
  `OpenApiSnapshotTest` fails when it is out of date; refresh it with
  `UPDATE_OPENAPI=true ./gradlew test --tests OpenApiSnapshotTest` (repo root).
- `bun run generate:api` turns it into `src/types/generated/openapi.ts`;
  `bun run typecheck` regenerates first. Derive types from `Schemas[...]`
  (`src/types/schema.ts`), never hand-write a backend shape.
- Response fields are always present; mark a record component `@Nullable`
  (jspecify) when it can be null, and the spec and types follow.
