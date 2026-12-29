/**
 * Server-only organisation auth. The org portal authenticates with signed
 * httpOnly cookies instead of Redux/localStorage, so all of its API traffic
 * happens server-side: server actions (login/logout), a session route handler
 * (verify/refresh) and the Next proxy gate.
 *
 * Never import this module from client code — it reads `process.env` and is
 * only safe in the Node runtime.
 */

import { headers as incomingHeaders } from "next/headers";
import { clientIpHeaders } from "@/lib/client-ip";
import { resolveBackendOrigin } from "@/lib/backend-origin";
import { decodeJwtPayload } from "@/lib/jwt";
import type {
  OrganisationUserResponse,
  OrgAuthResponse,
  OrgAuthStep,
  PageResponse,
  VerificationRequestResponse,
} from "@/types/api";
import type {
  DeleteOwnAccountRequest,
  LogoutRequest,
  OrgLoginRequest,
  OrgSignInCodeRequest,
  OrgTwoFactorRequest,
  RefreshTokenRequest,
} from "@/types/requests";

/** httpOnly cookies carrying the org session (access + rotating refresh). */
export const ORG_ACCESS_COOKIE = "org_access_token";
export const ORG_REFRESH_COOKIE = "org_refresh_token";
/** The 5-minute action token of a sign-in waiting for its code: kept server-side, never shown to the page. */
export const ORG_CHALLENGE_COOKIE = "org_sign_in_step";

/** Upper bound for the session cookies; the backend enforces the real TTL. */
export const ORG_COOKIE_MAX_AGE = 60 * 60 * 24 * 30;

export const orgCookieOptions = {
  httpOnly: true,
  sameSite: "lax" as const,
  secure: process.env.NODE_ENV === "production",
  path: "/org",
  maxAge: ORG_COOKIE_MAX_AGE,
};

/**
 * Absolute base URL of the backend for server-side calls (browser requests go
 * through the same-origin /api/v1 proxy instead). See resolveBackendOrigin.
 */
const API_SERVER_URL = resolveBackendOrigin();

// Org endpoints live at the platform's clean root origin (/{slug}/...), so the
// server-side calls skip the /api/v1 prefix the browser proxy adds.
const apiPath = (path: string) => `${API_SERVER_URL}${path}`;

/** Claims carried by the org access token (see backend OrgJwtService). */
export interface OrgJwtClaims {
  orgId?: number;
  orgSlug?: string;
  roles?: string[];
}

/** The organisation ID from the access token claims, if any. */
export function orgIdFromToken(accessToken: string): number | undefined {
  return decodeJwtPayload<OrgJwtClaims>(accessToken)?.orgId;
}

/** The organisation slug from the access token claims, if any (display-only). */
export function orgSlugFromToken(accessToken: string): string | undefined {
  return decodeJwtPayload<OrgJwtClaims>(accessToken)?.orgSlug;
}

type ApiResult<T> = { ok: true; data: T } | { ok: false; error: string; status: number };

/** The portal user's real IP for the server (see lib/client-ip): these calls leave from the console itself. */
async function forwardedClientIp(): Promise<Record<string, string>> {
  return clientIpHeaders(await incomingHeaders());
}

async function postJson<T>(
  path: string,
  body: unknown,
  token?: string,
  extraHeaders?: Record<string, string>,
): Promise<ApiResult<T>> {
  let res: Response;
  try {
    res = await fetch(apiPath(path), {
      method: "POST",
      headers: {
        Accept: "application/json",
        "Content-Type": "application/json",
        ...(token ? { Authorization: `Bearer ${token}` } : {}),
        ...extraHeaders,
        ...(await forwardedClientIp()),
      },
      body: JSON.stringify(body),
    });
  } catch {
    return { ok: false, error: "Could not reach the server. Please try again.", status: 0 };
  }
  if (!res.ok) {
    return { ok: false, error: await errorMessage(res), status: res.status };
  }
  if (res.status === 204) return { ok: true, data: undefined as T };
  return { ok: true, data: (await res.json()) as T };
}

async function errorMessage(res: Response): Promise<string> {
  try {
    const payload = (await res.json()) as { message?: string };
    if (payload.message) return payload.message;
  } catch {
    // non-JSON body — fall back to the status text
  }
  return res.statusText || "Request failed";
}

/** POST /{slug}/auth/login */
export function serverOrgLogin(
  platformSlug: string,
  body: OrgLoginRequest,
  userAgent?: string,
): Promise<ApiResult<OrgAuthResponse>> {
  const headers: Record<string, string> = {};
  if (userAgent) headers["User-Agent"] = userAgent;
  return postJson<OrgAuthResponse>(`/${platformSlug}/auth/login`, body, undefined, headers);
}

/** POST /{slug}/auth/login/code: the code a sign-in sent, with that response's {@code actionToken}. */
export function serverOrgLoginCode(
  platformSlug: string,
  actionToken: string,
  code: string,
  userAgent?: string,
): Promise<ApiResult<OrgAuthResponse>> {
  const headers: Record<string, string> = {};
  if (userAgent) headers["User-Agent"] = userAgent;
  const body: OrgSignInCodeRequest = { code };
  return postJson<OrgAuthResponse>(`/${platformSlug}/auth/login/code`, body, actionToken, headers);
}

/**
 * POST /{slug}/auth/refresh — a new session, or ACTION_REQUIRED (no tokens)
 * while a required step is open; the refresh token is then kept, not rotated.
 */
export function serverOrgRefresh(
  platformSlug: string,
  refreshToken: string,
  userAgent?: string,
): Promise<ApiResult<OrgAuthResponse>> {
  const body: RefreshTokenRequest = { refreshToken };
  const headers: Record<string, string> = {};
  if (userAgent) headers["User-Agent"] = userAgent;
  return postJson<OrgAuthResponse>(`/${platformSlug}/auth/refresh`, body, undefined, headers);
}

/** POST /{slug}/auth/logout — best effort (204 on success). */
export function serverOrgLogout(platformSlug: string, refreshToken: string): Promise<ApiResult<void>> {
  const body: LogoutRequest = { refreshToken };
  return postJson<void>(`/${platformSlug}/auth/logout`, body);
}

/** GET /{slug}/organisations/{orgId}/users/me */
export function serverOrgMe(
  platformSlug: string,
  organisationId: number,
  accessToken: string,
): Promise<ApiResult<OrganisationUserResponse>> {
  return getJson<OrganisationUserResponse>(
    `/${platformSlug}/organisations/${organisationId}/users/me`,
    accessToken,
  );
}

async function getJson<T>(path: string, token: string): Promise<ApiResult<T>> {
  let res: Response;
  try {
    res = await fetch(apiPath(path), {
      method: "GET",
      headers: { Accept: "application/json", Authorization: `Bearer ${token}`, ...(await forwardedClientIp()) },
    });
  } catch {
    return { ok: false, error: "Could not reach the server. Please try again.", status: 0 };
  }
  if (!res.ok) return { ok: false, error: await errorMessage(res), status: res.status };
  return { ok: true, data: (await res.json()) as T };
}

async function deleteJson<T>(path: string, token: string, body?: unknown): Promise<ApiResult<T>> {
  let res: Response;
  try {
    res = await fetch(apiPath(path), {
      method: "DELETE",
      headers: {
        Accept: "application/json",
        Authorization: `Bearer ${token}`,
        ...(body !== undefined ? { "Content-Type": "application/json" } : {}),
        ...(await forwardedClientIp()),
      },
      body: body !== undefined ? JSON.stringify(body) : undefined,
    });
  } catch {
    return { ok: false, error: "Could not reach the server. Please try again.", status: 0 };
  }
  if (res.status === 204) return { ok: true, data: undefined as T };
  if (!res.ok) return { ok: false, error: await errorMessage(res), status: res.status };
  return { ok: true, data: (await res.json()) as T };
}

async function putJson<T>(path: string, token: string, body: unknown): Promise<ApiResult<T>> {
  let res: Response;
  try {
    res = await fetch(apiPath(path), {
      method: "PUT",
      headers: {
        Accept: "application/json",
        "Content-Type": "application/json",
        Authorization: `Bearer ${token}`,
        ...(await forwardedClientIp()),
      },
      body: JSON.stringify(body),
    });
  } catch {
    return { ok: false, error: "Could not reach the server. Please try again.", status: 0 };
  }
  if (!res.ok) return { ok: false, error: await errorMessage(res), status: res.status };
  return { ok: true, data: (await res.json()) as T };
}

/** GET /{slug}/organisations/{orgId}/users/me/steps — what the user should still do. */
export function serverOrgSteps(
  platformSlug: string,
  organisationId: number,
  accessToken: string,
): Promise<ApiResult<OrgAuthStep[]>> {
  return getJson<OrgAuthStep[]>(`/${platformSlug}/organisations/${organisationId}/users/me/steps`, accessToken);
}

/** POST /{slug}/organisations/{orgId}/users/me/steps/{action}/dismiss — hides a recommendation. */
export function serverOrgDismissStep(
  platformSlug: string,
  organisationId: number,
  accessToken: string,
  action: OrgAuthStep["action"],
  days?: number,
): Promise<ApiResult<OrgAuthStep[]>> {
  return postJson<OrgAuthStep[]>(
    `/${platformSlug}/organisations/${organisationId}/users/me/steps/${action}/dismiss`,
    days === undefined ? {} : { days },
    accessToken,
  );
}

/** PUT /{slug}/organisations/{orgId}/users/me/two-factor — the user's own two-step sign-in. */
export function serverOrgSetTwoFactor(
  platformSlug: string,
  organisationId: number,
  accessToken: string,
  body: OrgTwoFactorRequest,
): Promise<ApiResult<OrganisationUserResponse>> {
  return putJson<OrganisationUserResponse>(
    `/${platformSlug}/organisations/${organisationId}/users/me/two-factor`,
    accessToken,
    body,
  );
}

/** How many of their own sessions the profile page lists. */
const OWN_SESSIONS_SHOWN = 50;

/** Session info returned by the backend. */
export interface OrgSessionInfo {
  sessionId: string;
  userId: number;
  userIdentifier: string;
  ipAddress: string | null;
  userAgent: string | null;
  createdAt: string;
  lastActivityAt: string;
  expiresAt: string;
  active: boolean;
  tokenCount: number;
}

/** GET /{slug}/organisations/{orgId}/sessions?userId={userId}: the user's own sessions, newest first, a page at a time. */
export async function serverOrgSessions(
  platformSlug: string,
  organisationId: number,
  userId: number,
  accessToken: string,
): Promise<ApiResult<PageResponse<OrgSessionInfo>>> {
  return getJson<PageResponse<OrgSessionInfo>>(
    `/${platformSlug}/organisations/${organisationId}/sessions?userId=${userId}&size=${OWN_SESSIONS_SHOWN}`,
    accessToken,
  );
}

/** POST /{slug}/organisations/{orgId}/users/me/delete-code */
export function serverOrgRequestDeletionCode(
  platformSlug: string,
  organisationId: number,
  accessToken: string,
  body: DeleteOwnAccountRequest,
): Promise<ApiResult<VerificationRequestResponse>> {
  return postJson<VerificationRequestResponse>(
    `/${platformSlug}/organisations/${organisationId}/users/me/delete-code`,
    body,
    accessToken,
  );
}

/** DELETE /{slug}/organisations/{orgId}/users/me — requires re-authentication. */
export function serverOrgDeleteAccount(
  platformSlug: string,
  organisationId: number,
  accessToken: string,
  body: DeleteOwnAccountRequest,
): Promise<ApiResult<void>> {
  return deleteJson<void>(
    `/${platformSlug}/organisations/${organisationId}/users/me`,
    accessToken,
    body,
  );
}
