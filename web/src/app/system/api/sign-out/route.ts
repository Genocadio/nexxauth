import { NextResponse, type NextRequest } from "next/server";
import { SYSTEM_COOKIE, errorBody, isSameOrigin, systemCookieOptions } from "@/lib/system-session";

/** POST /system/api/sign-out: forgets the owner session (owner tokens have no refresh to revoke). */
export function POST(request: NextRequest) {
  if (!isSameOrigin(request)) {
    return NextResponse.json(errorBody("Cross-site request refused"), { status: 403 });
  }
  const response = new NextResponse(null, { status: 204 });
  response.cookies.set(SYSTEM_COOKIE, "", { ...systemCookieOptions, maxAge: 0 });
  return response;
}
