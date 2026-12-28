import { NextResponse, type NextRequest } from "next/server";
import { CLIENT_IP_HEADER, PROXY_SECRET_HEADER, clientIpHeaders } from "@/lib/client-ip";
import { ORG_ACCESS_COOKIE } from "@/lib/org-auth";
import { SYSTEM_COOKIE } from "@/lib/system-session";

/** Owner pages open without a session: sign-in, first-password setup, and the API routes (which answer 401 themselves). */
const SYSTEM_OPEN = /^\/system\/(sign-in|setup|api)(\/|$)/;

/**
 * Next 16 proxy (the middleware convention, renamed in v16). Fast auth gates:
 * - org portal profile pages need the org session cookie, else the portal login;
 * - system owner pages need the owner session cookie, else /system/sign-in.
 *
 * Cookie *presence* is only a fast path: the backend verifies every token on
 * every call, and an expired one sends the page back to sign-in.
 */
export function proxy(request: NextRequest) {
  const { pathname } = request.nextUrl;
  if (pathname.startsWith("/api/v1/")) {
    return withClientIp(request);
  }
  if (pathname.endsWith("/profile") && pathname.startsWith("/org/") && !request.cookies.has(ORG_ACCESS_COOKIE)) {
    return NextResponse.redirect(new URL(pathname.slice(0, -"/profile".length), request.url));
  }
  if (pathname.startsWith("/system") && !SYSTEM_OPEN.test(pathname) && !request.cookies.has(SYSTEM_COOKIE)) {
    return NextResponse.redirect(new URL("/system/sign-in", request.url));
  }
  return NextResponse.next();
}

/**
 * API calls the rewrites forward to the server: they carry the user's real IP
 * (see lib/client-ip). Headers of those names sent by the browser are dropped.
 */
function withClientIp(request: NextRequest) {
  const headers = new Headers(request.headers);
  headers.delete(CLIENT_IP_HEADER);
  headers.delete(PROXY_SECRET_HEADER);
  for (const [name, value] of Object.entries(clientIpHeaders(request.headers))) headers.set(name, value);
  return NextResponse.next({ request: { headers } });
}

export const config = {
  matcher: ["/api/v1/:path*", "/org/:path*/profile", "/system", "/system/:path*"],
};
