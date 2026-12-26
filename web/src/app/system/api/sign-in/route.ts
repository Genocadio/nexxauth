import type { NextRequest } from "next/server";
import { exchangeForSession } from "@/lib/system-auth-route";

/** POST /system/api/sign-in: email and password for an owner session cookie. */
export function POST(request: NextRequest) {
  return exchangeForSession(request, "/system/sign-in");
}
