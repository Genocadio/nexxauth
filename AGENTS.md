# AGENTS.md — Nexxauth Operating Contract

Multi-tenant authentication platform for **Nexxserve**: Java 21 / Spring Boot 4.1 backend (`src/`) + Next.js 16 / React 19 / TypeScript / Bun console (`web/`), PostgreSQL 16 + Flyway, Redis/Caffeine Bucket4j rate limiting.

## 1. Non-Negotiable Invariants
1. **Strict Stack Isolation**: Platform auth (HS256, `/auth/*`, `SUPER_USER`/`READ_ONLY` memberships) and Organisation auth (per-org RS256 `kid`, `/*/organisations/...`, org RBAC) never mix. Org tokens are always rejected (401) on platform routes. The System owner stack (`/system/**`, `AI_CONTEXT/ARCHITECTURE.md` §2) is a third, separate one: its tokens work nowhere else and no other token works there.
2. **Backend Boundaries**: Use Gradle wrapper (`./gradlew`) only—never Maven. Validate incoming DTOs with Jakarta Bean Validation (`@Valid`); prefer immutable Java `record`s + MapStruct mappers; never return JPA `@Entity` from controllers. Flyway migrations (`src/main/resources/db/migration/`) are append-only.
3. **Frontend & OpenAPI Lockstep**: Use Bun (`bun`) only in `web/`—never `npm`/`pnpm`/`yarn`. Backend DTOs own the API contract (`@Nullable` via jspecify when nullable). Never hand-write backend response types or edit `web/openapi.json` / `web/src/types/generated/openapi.ts`—refresh via `UPDATE_OPENAPI=true ./gradlew test --tests OpenApiSnapshotTest` and `cd web && bun run generate:api`, then derive from `Schemas[...]` (`web/src/types/schema.ts`).
4. **Preserve Defenses & Behaviour**: Never weaken Bucket4j rate limits, refresh-token rotation + reuse detection, account lockouts, audit logging, or `OnboardingGate` / console boundaries. No `any` (TS), raw types (Java), or empty `catch` blocks.
5. **Smallest Viable Diff**: Search shared types/models before adding new ones; touch only files needed for the task.

## 2. Fast Verification (Run Narrowest Scope First)
- **Single Java test**: `./gradlew test --tests ClassName` (Redis tests: add `-PincludeRedisTests`)
- **Refresh OpenAPI snapshot**: `UPDATE_OPENAPI=true ./gradlew test --tests OpenApiSnapshotTest`
- **Full backend gate**: `./gradlew check`
- **Single frontend test**: `cd web && bun run test src/path/to/file.test.ts`
- **Full frontend gate**: `cd web && bun run typecheck && bun run lint && bun run test`
- **Playwright E2E (targeted)**: `cd web && bun run test:e2e e2e/organisations.spec.ts`

## 3. Progressive Context Index (Read ONLY When Relevant)
- **Packages, console routes, docs, do-not-read paths** → `AI_CONTEXT/PROJECT_MAP.md`
- **Filter chain, two auth stacks, onboarding wizard, console layout, NexxNotify contract** → `AI_CONTEXT/ARCHITECTURE.md`
- **Java/Spring Boot, Next.js/Bun & type-reuse conventions** → `AI_CONTEXT/CONVENTIONS.md`
- **Resuming or handing off active work** → `AI_CONTEXT/CURRENT_WORK.md`
- **Heavy reference docs (grep specific headings—do NOT read in full)**: `README.md` (45 KB), `docs/FLOWS.md` (720 lines), `docs/CLIENT_API.md`.

## 4. Token & Workflow Discipline
- Never read or edit `build/`, `.gradle/`, `web/.next/`, `web/node_modules/`, `web/bun.lock`, `web/openapi.json` (423 KB), `web/src/types/generated/openapi.ts` (365 KB), `web/tsconfig.tsbuildinfo`, `web/test-results/`, `uiplan/`, or real `.env` files (`.env.example` files are fine).
- **This applies to shell commands too** (`cat`, `head`, `less`, `grep -r` without excludes): tool deny-lists only cover file-read tools. To find a backend shape, read the Java DTO or `web/src/types/schema.ts`. If you must look in the generated file, grep one name in that file only (`grep -n 'Name' web/src/types/generated/openapi.ts | head`): search tools skip it, as `.ignore` hides it.
- **No auto-screenshots or browser/Playwright E2E**: Never take screenshots, open browser tools, or run `bun run test:e2e` unless explicitly requested; default to fast Java unit tests + `bun run typecheck && bun run lint && bun run test` and state if browser E2E was not run. When visual checks are requested, prefer DOM inspection over screenshots, keep shots minimal, and `handoff` right after.
- **One exception: the Next.js 16 docs** that `web/AGENTS.md` asks you to read. File tools and search are blocked from `node_modules`, so use the shell: `grep -rln 'topic' web/node_modules/next/dist/docs`, then `sed -n '1,120p' <that file>`. Never open anything else in `node_modules`.
- Each rule has one home: this file (invariants, commands) or `AI_CONTEXT/` (detail). Tool-specific files (`.claude/rules/`, skills) only point here—edit rules here, not there.
- Use `code-explorer` for cross-layer discovery and `test-specialist` for verbose Gradle/Vitest/Playwright logs when available.
- **Push config & commit message (`push` script)**: Maintain untracked `.push.yml` (create via `push --init` if missing; update `branch:` whenever switching or requesting a new branch—`push` creates it if absent—and add scratch dirs to `exclude:`). After code changes, maintain untracked `AI_CONTEXT/COMMIT_MSG.md` (overwrite if missing or starting with `<!-- COMMITTED:`; update/append new changes if still uncommitted). When asked to commit or push, always use `push` (`push -c` for commit-only, `push` for commit+push)—never raw `git commit`/`git push`.
- Before ending a session or switching tools, update `AI_CONTEXT/CURRENT_WORK.md` (<= 40 lines, local only—git-ignored).
