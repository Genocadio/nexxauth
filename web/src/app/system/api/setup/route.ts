import type { NextRequest } from "next/server";
import { exchangeForSession } from "@/lib/system-auth-route";

/** POST /system/api/setup: the one-time setup token and a first password, for an owner session cookie. */
export function POST(request: NextRequest) {
  return exchangeForSession(request, "/system/setup");
}
