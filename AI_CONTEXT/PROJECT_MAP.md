# PROJECT_MAP.md — Nexxauth

## Backend (`src/main/java/com/nexxserve/nexxauth/`)
| Path | Responsibility | Key Entrypoints |
|---|---|---|
| `NexxauthApplication.java`, `config/` | Spring Boot 4.1 bootstrap, beans, CORS, Redis/Caffeine, OpenAPI | `NexxauthApplication.java` |
| `controller/` | REST controllers split by domain | `HealthController.java`, `platform/`, `organisation/`, `orgauth/`, `integration/` |
| `security/` | Filter chain, JWT (HS256 + per-org RS256), Bucket4j, lockouts, principals | `SecurityConfig.java`, `jwt/`, `ratelimit/`, `lockout/`, `client/`, `web/`, `AuthenticatedUser.java`, `OrgActor.java`, `OrgUserPrincipal.java` |
| `service/` | Transactional domain logic & access re-checks | Platform, org, user, payment, notification & webhook services |
| `entity/`, `repository/` | JPA entities & Spring Data repositories | `Platform*`, `Organisation*`, `Payment*`, `NotificationDelivery*`, `LogEntry*` |
| `dto/`, `mapper/`, `validation/` | Request/response `record` DTOs, MapStruct mappers, custom validators | `dto/request/`, `dto/response/`, `mapper/` |
| `exception/`, `util/` | Unified API error handling & helpers | `ClientIps.java`, `RefreshTokens.java`, `Slugs.java`, `Usernames.java` |
| `src/main/resources/db/migration/` | Flyway PostgreSQL schema migrations (`V1`..`V52+`, append-only) | `V1__init_schema.sql` .. `V52__client_services.sql` |
| `src/test/` | JUnit 5 + H2 integration/hardening tests + `OpenApiSnapshotTest` | `src/test/java/com/nexxserve/nexxauth/` |

## Frontend Console (`web/`)
| Path | Responsibility | Key Files |
|---|---|---|
| `web/src/app/` | Next.js 16 App Router pages | `/login`, `/register`, `/start`, `/invite/[token]`, `/console/*` (`overview`, `organisations`, `onboarding/[platformSlug]`, `services`, `users`, `logs`, `profile`, `welcome`), `/org/[platformSlug]`, `/docs/[platformSlug]`, `/system/*` (owner: `sign-in`, `setup`, platforms, `nexxnotify`, `api/*`) |
| `web/src/components/` | UI components by domain | `layout/` (`console-shell.tsx`, `onboarding-gate.tsx`, `nav-items.tsx`), `auth/`, `landing/`, `org/`, `organisations/`, `payments/`, `setup/`, `shared/`, `ui/` |
| `web/src/api/`, `hooks/`, `store/` | API client, React Query hooks, Redux Toolkit state | `hooks/use-auth.ts`, `store/` |
| `web/src/lib/` | Pure domain/navigation/validation helpers | `setup-journey.ts`, `org-sections.ts`, `console-search.ts`, `validation.ts` |
| `web/src/types/` | Shared frontend types derived from OpenAPI | `schema.ts`, `api.ts`, `requests.ts` |
| `web/e2e/`, `web/src/__tests__/` | Playwright E2E and Vitest unit tests | `e2e/organisations.spec.ts` |

## Docs, Scripts & Deploy
- `docs/FLOWS.md` (720 lines — grep by section heading), `docs/CLIENT_API.md`, `docs/NEXXNOTIFY_DELIVERY_STATUS.md`
- `scripts/smoke-test.sh` (live API smoke checks), `Dockerfile`, `web/Dockerfile`, `compose.yaml`, `compose.prod.yaml`
- Sibling service: `../nexxnotify/`

## Do-Not-Read / Heavy Paths
- `web/openapi.json` (423 KB) & `web/src/types/generated/openapi.ts` (365 KB) — generated from Java DTOs; inspect Java `dto/` or `web/src/types/schema.ts` instead.
- `uiplan/` — untracked reference Next.js prototype (ignore during normal code work).
- `build/`, `.gradle/`, `web/.next/`, `web/node_modules/`, `web/bun.lock`, `web/tsconfig.tsbuildinfo`, `web/test-results/`, `README.md` (45 KB — grep headings only).
