import { NextResponse, type NextRequest } from "next/server";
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
  if (pathname.endsWith("/profile") && pathname.startsWith("/org/") && !request.cookies.has(ORG_ACCESS_COOKIE)) {
    return NextResponse.redirect(new URL(pathname.slice(0, -"/profile".length), request.url));
  }
  if (pathname.startsWith("/system") && !SYSTEM_OPEN.test(pathname) && !request.cookies.has(SYSTEM_COOKIE)) {
    return NextResponse.redirect(new URL("/system/sign-in", request.url));
  }
  return NextResponse.next();
}

export const config = {
  matcher: ["/org/:path*/profile", "/system", "/system/:path*"],
};
