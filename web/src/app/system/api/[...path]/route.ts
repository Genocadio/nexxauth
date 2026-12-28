import { NextResponse, type NextRequest } from "next/server";
import { clientIpHeaders } from "@/lib/client-ip";
import { SYSTEM_COOKIE, backendUrl, errorBody, isSameOrigin, systemCookieOptions } from "@/lib/system-session";

/**
 * /system/api/{path}: the owner console's only way to the owner API. Adds the
 * session cookie's token as a bearer header, refuses cross-site writes, and
 * drops the cookie when the backend says the session is over.
 */
async function forward(request: NextRequest, ctx: { params: Promise<{ path: string[] }> }) {
  const { path } = await ctx.params;
  if (request.method !== "GET" && !isSameOrigin(request)) {
    return NextResponse.json(errorBody("Cross-site request refused"), { status: 403 });
  }
  const token = request.cookies.get(SYSTEM_COOKIE)?.value;
  if (!token) {
    return NextResponse.json(errorBody("Sign in again"), { status: 401 });
  }
  // Each segment is encoded, so no path can leave /system/.
  const target = backendUrl(`/system/${path.map(encodeURIComponent).join("/")}`, request.nextUrl.search);
  const hasBody = request.method !== "GET" && request.method !== "DELETE";
  let res: Response;
  try {
    res = await fetch(target, {
      method: request.method,
      headers: {
        Authorization: `Bearer ${token}`,
        ...(hasBody ? { "Content-Type": "application/json" } : {}),
        ...clientIpHeaders(request.headers),
      },
      body: hasBody ? await request.text() : undefined,
      cache: "no-store",
    });
  } catch {
    return NextResponse.json(errorBody("The server could not be reached"), { status: 503 });
  }
  const response = new NextResponse(res.status === 204 ? null : await res.text(), {
    status: res.status,
    headers: { "Content-Type": res.headers.get("content-type") ?? "application/json" },
  });
  if (res.status === 401) {
    response.cookies.set(SYSTEM_COOKIE, "", { ...systemCookieOptions, maxAge: 0 });
  }
  return response;
}

export { forward as GET, forward as POST, forward as PUT, forward as DELETE };
