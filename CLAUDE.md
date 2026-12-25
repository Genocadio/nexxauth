# Code Quality & Architecture Rules

## 1. Structure & Size Limits
- Keep functions focused on a single responsibility (target ~40 lines).
- Keep new files under ~250–300 lines; split by responsibility when larger.
- Max nesting depth: 3 levels. Prefer early returns and guard clauses.
- Size limits are guidelines. Don't split cohesive code just to hit a number.
- Avoid "god" services, catch-all `utils` files, and speculative abstractions.

## 2. Reusable Data Types
- **Search first:** Before creating a type, interface, struct, DTO, record, or schema, search the shared types/models directory for an existing match.
- **Derive, don't duplicate:** Within a layer, build variants from base types instead of copying fields.
- **Single source of truth:** Define each shape once per layer. Database entities and API DTOs are intentionally separate, even when their fields overlap.
- **Across the API:** Backend DTOs own the contract. Generate frontend types from the OpenAPI spec with `bun run generate:api`; don't handwrite them.
- **Keep types lean:** No unused speculative fields.

## 3. Reuse & Abstraction
- Extract shared logic into a helper/module once it appears in **3+ places**.
- Check existing repo helpers and the standard library before writing new utilities.

## 4. Cleanup & Changes
- Remove dead code, unused imports, and obsolete types that your change creates.
- Keep diffs scoped to the task. Don't reformat or split existing files unless asked; mention oversized files instead.

## 5. Verification
- Before finishing, run the checks below for each stack you changed and fix any failures you caused.
- Add or update tests for changed behavior. For bug fixes, add a test that fails without the fix.
- Don't swallow errors silently. Validate external input at the boundary.
- Don't bypass checks or skip tests. If a suppression is truly unavoidable, scope it to the smallest element and comment why.
- If something couldn't be verified, say so.

## 6. Frontend (Next.js / TypeScript)
- **Tooling:** Use Bun only. Don't use `npm`, `pnpm`, or `yarn`, or commit their lockfiles.
- **Types:** Reuse shared types in `src/types/` and the generated API types. Derive variants with `Pick`, `Omit`, `Partial`, or Zod `.pick()`/`.extend()`.
- **Schemas:** Infer types from Zod schemas with `z.infer`; don't declare a matching interface by hand.
- **Boundaries:** Default to Server Components; add `'use client'` only where interactivity, client hooks, or browser APIs require it. Validate form and API inputs with Zod.
- **No shortcuts:** Don't use `any`; use `unknown` and narrow it.
- **Verify:** `bun run typecheck && bun run lint && bun run test`. Scope tests to the changed module while iterating.

## 7. Backend (Java / Spring Boot)
- **Tooling:** Use the Gradle wrapper (`./gradlew`) only. Don't add Maven files.
- **Types & DTOs:** Reuse domain models in `.../model/` and shared DTOs in `.../dto/`. Prefer immutable `record`s for request/response DTOs, and MapStruct or shared mappers over manual field copying.
- **Boundaries:** Validate incoming DTOs at the controller with Jakarta Bean Validation (`@Valid`, `@NotNull`, etc.). Never return JPA `@Entity` classes from controllers.
- **No shortcuts:** Don't use raw types or empty `catch` blocks.
- **Verify:** `./gradlew check`. Use `./gradlew test --tests ClassName` while iterating.

## 8. Backend (Go)
- **Types:** Reuse domain structs in `internal/<domain>/`. Use struct embedding only when the promoted fields and methods are intended, not just to save typing.
- **Interfaces:** Keep them small and define them where they're consumed. Don't add one until there's a real need, such as a second implementation or a test seam.
- **Errors:** Never discard errors with `_` unless a comment explains why. Wrap with context using `fmt.Errorf("doing x: %w", err)` and check with `errors.Is`/`errors.As`. Don't `panic` for expected failures.
- **Context & concurrency:** Pass `context.Context` as the first parameter for I/O or cancellable work; don't store it in structs. Every goroutine needs a clear way to stop.
- **Boundaries:** Decode requests into dedicated request structs and validate them in the handler. Don't expose database structs in API responses.
- **No shortcuts:** Avoid `any` where a concrete type or generic works, and avoid mutable package-level state.
- **Tests:** Prefer table-driven tests when several cases share the same logic.
- **Verify:** Run `gofmt` on changed files, then `go vet ./... && golangci-lint run && go test -race ./...`. Use `go test ./path/to/pkg -run TestName` while iterating.
