/**
 * Shared handler for the owner's sign-in and setup routes: both send the form
 * to the backend and, on success, keep the returned token in the session
 * cookie only. Server-only.
 */
import { clientIpHeaders } from "@/lib/client-ip";
import { NextResponse, type NextRequest } from "next/server";
import { SYSTEM_COOKIE, backendUrl, errorBody, isSameOrigin, systemCookieOptions } from "@/lib/system-session";
import type { Schemas } from "@/types/schema";

type Session = Schemas["SystemSessionResponse"];

export async function exchangeForSession(request: NextRequest, backendPath: string): Promise<NextResponse> {
  if (!isSameOrigin(request)) {
    return NextResponse.json(errorBody("Cross-site request refused"), { status: 403 });
  }
  let res: Response;
  try {
    res = await fetch(backendUrl(backendPath), {
      method: "POST",
      headers: { "Content-Type": "application/json", ...clientIpHeaders(request.headers) },
      body: await request.text(),
      cache: "no-store",
    });
  } catch {
    return NextResponse.json(errorBody("The server could not be reached"), { status: 503 });
  }
  if (!res.ok) {
    return new NextResponse(await res.text(), { status: res.status, headers: { "Content-Type": "application/json" } });
  }
  const session = (await res.json()) as Session;
  const response = NextResponse.json({ email: session.email });
  response.cookies.set(SYSTEM_COOKIE, session.accessToken, { ...systemCookieOptions, maxAge: session.expiresIn });
  return response;
}
