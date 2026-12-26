# CONVENTIONS.md — Nexxauth
<!-- Detail behind AGENTS.md §1. Rules stated there (Gradle/Bun only, @Valid DTOs, no entities in responses,
     append-only Flyway, OpenAPI lockstep, no `any`/raw types/empty catch) are not repeated here. -->

## General Structure & Reuse
- Keep functions focused (~40 lines guideline), new files under ~250–300 lines, and nesting <= 3 levels (use early returns). Do not split cohesive code purely for line counts.
- Search existing types/DTOs/helpers before creating new ones; extract shared logic once used in **3+ places**.
- Remove dead code, unused imports, and obsolete types created by your change; do not reformat unrelated files.

## Backend (Java 21 / Spring Boot 4.1)
- Thin controllers: validate the request `record` → call a transactional service (which re-checks access) → map with MapStruct (`mapper/`), never by copying fields by hand.
- Reuse `dto/request/` + `dto/response/` records; mark nullable response components `@Nullable` (jspecify) so OpenAPI and TypeScript stay accurate.
- Never log passwords, secrets, raw tokens or signing keys. Scope any unavoidable warning suppression tightly with a comment.

## Frontend (Next.js 16 / React 19 / TypeScript / Bun)
- Derive variants of `Schemas[...]` (`web/src/types/schema.ts`) with `Pick`, `Omit`, `Partial`, or Zod `.pick()`/`.extend()`; infer form types with `z.infer`, never a duplicate interface.
- Default to Server Components; add `'use client'` only for interactivity, client hooks, or browser APIs. Guard `window` during SSR.
- Console navigation (see `ARCHITECTURE.md` §5): flat `?tab=` values via `lib/org-sections.ts`; links inside an organisation stay inside it (`orgSectionHref`); keep `OnboardingGate` scoped to the working org; use monochrome tokens from `app/globals.css`, not Tailwind palette colours.
- Next.js 16 differs from older versions: check `web/node_modules/next/dist/docs/` before using an unfamiliar API or file convention (read them with the shell, see `AGENTS.md` §4). Keep the generated block in `web/AGENTS.md` (`next dev` rewrites it).

## Tests
- Test behaviour, auth isolation and malformed-input hardening, not private implementation details.
- A bug fix gets a regression test that fails without the fix. Never skip tests or bypass checks.
- Redis tests (`@Tag("redis")`) are excluded by default; run them with `-PincludeRedisTests` when Redis is up.

## Deploy
- Keep the `bootJar` name fixed (`nexxauth.jar`); the Dockerfile copies it without globbing.
- Never bake secrets (`.env`, JWT secret, DB credentials) into Dockerfiles or compose files; keep env vars aligned with `.env.prod.example` and `web/.env.example`.
- Keep `/actuator/prometheus` behind `METRICS_SCRAPE_TOKEN`, and images minimal and non-root.
