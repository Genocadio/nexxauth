type BackendEnv = Record<string, string | undefined>;

/**
 * The backend's base URL for server-side calls (route handlers). Docker sets
 * API_SERVER_URL to the internal address; Vercel has only BACKEND_URL, the
 * same one next.config.ts proxies /api/v1 to.
 */
export function resolveBackendOrigin(env: BackendEnv = process.env): string {
  return (env.API_SERVER_URL || env.BACKEND_URL || "http://localhost:8080").replace(/\/+$/, "");
}
