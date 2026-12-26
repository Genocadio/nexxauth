/**
 * Server-only session for the system owner console. The owner's access token
 * lives in an httpOnly, SameSite=Strict cookie scoped to /system, so page
 * scripts never see it; every owner API call goes through the /system/api
 * route handlers, which attach it. Never import this module from client code.
 */
import type { NextRequest } from "next/server";
import { resolveBackendOrigin } from "@/lib/backend-origin";

export const SYSTEM_COOKIE = "nexx_system_session";

export const systemCookieOptions = {
  httpOnly: true,
  sameSite: "strict" as const,
  secure: process.env.NODE_ENV === "production",
  path: "/system",
};

const API_SERVER_URL = resolveBackendOrigin();

/** The backend URL of an owner API path such as `/system/platforms`. */
export function backendUrl(path: string, search = ""): string {
  return `${API_SERVER_URL}${path}${search}`;
}

/**
 * Whether a state-changing request comes from this console itself. The
 * SameSite=Strict cookie already stops cross-site requests from carrying the
 * session; this also refuses any request whose Origin is another site.
 */
export function isSameOrigin(request: NextRequest): boolean {
  const origin = request.headers.get("origin");
  if (!origin) return request.headers.get("sec-fetch-site") !== "cross-site";
  const host = request.headers.get("x-forwarded-host") ?? request.headers.get("host");
  try {
    return new URL(origin).host === host;
  } catch {
    return false;
  }
}

/** The JSON error body the console shows for a refused request. */
export function errorBody(message: string) {
  return { message };
}
