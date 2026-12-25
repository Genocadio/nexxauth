/**
 * The backend's API schemas, generated from `openapi.json` by `bun run generate:api`.
 * The backend's records own the contract: derive console types from these instead of
 * writing them by hand, so a contract change shows up as a type error.
 */
import type { components } from "@/types/generated/openapi";

export type Schemas = components["schemas"];
