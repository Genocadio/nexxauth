"use server";

import { cookies, headers } from "next/headers";
import { redirect } from "next/navigation";
import { revalidatePath } from "next/cache";
import {
  ORG_ACCESS_COOKIE,
  ORG_CHALLENGE_COOKIE,
  ORG_REFRESH_COOKIE,
  orgCookieOptions,
  serverOrgDeleteAccount,
  serverOrgDismissStep,
  serverOrgLogin,
  serverOrgLoginCode,
  serverOrgLogout,
  serverOrgRequestDeletionCode,
  serverOrgSetTwoFactor,
} from "@/lib/org-auth";
import { fetchOrgSession } from "@/lib/org-session";
import { orgLoginSchema } from "@/lib/validation";
import type { DeleteOwnAccountRequest } from "@/types/requests";
import type { OrgAuthResponse, OrgAuthStep, VerificationRequestResponse } from "@/types/api";

export interface OrgLoginInput {
  platformSlug: string;
  organisationId: number;
  identifier: string;
  password: string;
}

/**
 * A sign-in that did not finish: an error, or {@code codeSent} when the user
 * must type the code just sent to them ({@code message} says where).
 */
export type OrgLoginResult =
  | { ok: true }
  | { ok: false; error: string }
  | { ok: false; codeSent: true; message: string };

/**
 * Sign an organisation user in: authenticates against the backend, stores the
 * session in httpOnly cookies (never visible to JS), then redirects to the
 * server-rendered profile. The Next proxy gate and the session route handler
 * both trust these cookies on subsequent requests.
 */
export async function loginOrg(input: OrgLoginInput): Promise<OrgLoginResult> {
  const parsed = orgLoginSchema.safeParse({
    identifier: input.identifier,
    password: input.password,
  });
  if (!parsed.success) {
    return { ok: false, error: "Please fix the highlighted fields." };
  }
  const { platformSlug, organisationId, identifier, password } = input;

  const headerStore = await headers();
  const userAgent = headerStore.get("user-agent") ?? undefined;
  const result = await serverOrgLogin(platformSlug, { organisationId, identifier, password }, userAgent);
  if (!result.ok) return { ok: false, error: result.error };
  return finishSignIn(platformSlug, organisationId, result.data);
}

/** Finishes a sign-in that is waiting for its code (sent by {@link loginOrg}). */
export async function confirmOrgSignInCode(
  platformSlug: string,
  organisationId: number,
  code: string,
): Promise<OrgLoginResult> {
  if (!/^\d{4,10}$/.test(code.trim())) return { ok: false, error: "Enter the code from the message." };
  const cookieStore = await cookies();
  const actionToken = cookieStore.get(ORG_CHALLENGE_COOKIE)?.value;
  if (!actionToken) return { ok: false, error: "This sign-in timed out. Sign in again." };
  const userAgent = (await headers()).get("user-agent") ?? undefined;
  const result = await serverOrgLoginCode(platformSlug, actionToken, code.trim(), userAgent);
  if (!result.ok) {
    return { ok: false, error: result.status === 401 ? "This sign-in timed out. Sign in again." : result.error };
  }
  return finishSignIn(platformSlug, organisationId, result.data);
}

/**
 * A session: cookies set, on to the profile. A sent code: its action token
 * kept in a short httpOnly cookie for {@link confirmOrgSignInCode}. Any other
 * required step cannot be done here: its message says what to do.
 */
async function finishSignIn(
  platformSlug: string,
  organisationId: number,
  data: OrgAuthResponse,
): Promise<OrgLoginResult> {
  const cookieStore = await cookies();
  if (data.status === "AUTHENTICATED") {
    cookieStore.set(ORG_CHALLENGE_COOKIE, "", { ...orgCookieOptions, maxAge: 0 });
    cookieStore.set(ORG_ACCESS_COOKIE, data.accessToken, orgCookieOptions);
    cookieStore.set(ORG_REFRESH_COOKIE, data.refreshToken, orgCookieOptions);
    redirect(`/org/${platformSlug}/${organisationId}/profile`);
  }
  const steps = data.steps ?? [];
  const code = steps.find((step) => step.action === "OTP_NEEDED" && step.codeSent);
  if (code) {
    cookieStore.set(ORG_CHALLENGE_COOKIE, data.actionToken, { ...orgCookieOptions, maxAge: data.expiresInSeconds });
    return { ok: false, codeSent: true, message: code.message };
  }
  cookieStore.set(ORG_CHALLENGE_COOKIE, "", { ...orgCookieOptions, maxAge: 0 });
  const required = steps.filter((step) => step.level === "REQUIRED").map((step) => step.message);
  return {
    ok: false,
    error: required.length > 0
      ? `${required.join(" ")} Do this in your app, then sign in here.`
      : "This account has a sign-in step to finish first. Sign in from your app.",
  };
}

function clearOrgCookies(): Promise<void> {
  // Delete with the exact same attributes the cookies were set with (notably
  // Path=/org) — a plain delete would send Path=/ and leave the session alive.
  return cookies().then((cookieStore) => {
    cookieStore.set(ORG_ACCESS_COOKIE, "", { ...orgCookieOptions, maxAge: 0 });
    cookieStore.set(ORG_REFRESH_COOKIE, "", { ...orgCookieOptions, maxAge: 0 });
  });
}

/** Revoke the session (best effort) and drop the cookies, back to the login. */
export async function logoutOrg(platformSlug: string, organisationId: number): Promise<void> {
  const cookieStore = await cookies();
  const refreshToken = cookieStore.get(ORG_REFRESH_COOKIE)?.value;
  if (refreshToken) {
    await serverOrgLogout(platformSlug, refreshToken).catch(() => undefined);
  }
  await clearOrgCookies();
  redirect(`/org/${platformSlug}/${organisationId}`);
}

/** Send a one-time code for the self-delete confirmation step. */
export async function requestOrgDeletionCode(
  platformSlug: string,
  organisationId: number,
  body: DeleteOwnAccountRequest,
): Promise<OrgActionResult<VerificationRequestResponse>> {
  const session = await fetchOrgSession(platformSlug);
  const accessToken = (await cookies()).get(ORG_ACCESS_COOKIE)?.value;
  if (!session.authenticated || !accessToken) return { ok: false, error: "Your session has expired." };
  const result = await serverOrgRequestDeletionCode(platformSlug, organisationId, accessToken, body);
  return result.ok ? { ok: true, data: result.data } : { ok: false, error: result.error };
}

/**
 * Delete the signed-in user's own account after re-authentication. The backend
 * verifies the password/code independently; this action only gates on a live
 * session and then clears the local cookies on success.
 */
export async function deleteOrgAccount(
  platformSlug: string,
  organisationId: number,
  body: DeleteOwnAccountRequest,
): Promise<OrgActionResult<null>> {
  const session = await fetchOrgSession(platformSlug);
  const accessToken = (await cookies()).get(ORG_ACCESS_COOKIE)?.value;
  if (!session.authenticated || !accessToken) return { ok: false, error: "Your session has expired." };
  const result = await serverOrgDeleteAccount(platformSlug, organisationId, accessToken, body);
  if (!result.ok) return { ok: false, error: result.error };
  await clearOrgCookies();
  redirect(`/org/${platformSlug}/${organisationId}?accountDeleted=1`);
}

export type OrgActionResult<T> = { ok: true; data: T } | { ok: false; error: string };

/** The signed-in user's access token, or null once the session has ended. */
async function liveAccessToken(platformSlug: string): Promise<string | null> {
  const session = await fetchOrgSession(platformSlug);
  const accessToken = (await cookies()).get(ORG_ACCESS_COOKIE)?.value;
  return session.authenticated && accessToken ? accessToken : null;
}

/** Turns the user's own two-step sign-in on or off; the current password confirms it. */
export async function setOrgTwoFactor(
  platformSlug: string,
  organisationId: number,
  enabled: boolean,
  currentPassword: string,
): Promise<OrgActionResult<null>> {
  const accessToken = await liveAccessToken(platformSlug);
  if (!accessToken) return { ok: false, error: "Your session has expired." };
  const result = await serverOrgSetTwoFactor(platformSlug, organisationId, accessToken, { enabled, currentPassword });
  if (!result.ok) {
    return { ok: false, error: result.status === 401 ? "That password is not right." : result.error };
  }
  revalidatePath(`/org/${platformSlug}/${organisationId}/profile`);
  return { ok: true, data: null };
}

/** Hides a recommended step for 30 days. */
export async function dismissOrgStep(
  platformSlug: string,
  organisationId: number,
  action: OrgAuthStep["action"],
): Promise<OrgActionResult<null>> {
  const accessToken = await liveAccessToken(platformSlug);
  if (!accessToken) return { ok: false, error: "Your session has expired." };
  const result = await serverOrgDismissStep(platformSlug, organisationId, accessToken, action);
  if (!result.ok) return { ok: false, error: result.error };
  revalidatePath(`/org/${platformSlug}/${organisationId}/profile`);
  return { ok: true, data: null };
}
