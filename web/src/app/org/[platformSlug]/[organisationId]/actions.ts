"use server";

import { cookies, headers } from "next/headers";
import { redirect } from "next/navigation";
import {
  ORG_ACCESS_COOKIE,
  ORG_REFRESH_COOKIE,
  orgCookieOptions,
  serverOrgDeleteAccount,
  serverOrgLogin,
  serverOrgLogout,
  serverOrgRequestDeletionCode,
} from "@/lib/org-auth";
import { fetchOrgSession } from "@/lib/org-session";
import { orgLoginSchema } from "@/lib/validation";
import type { DeleteOwnAccountRequest } from "@/types/requests";
import type { VerificationRequestResponse } from "@/types/api";

export interface OrgLoginInput {
  platformSlug: string;
  organisationId: number;
  identifier: string;
  password: string;
}

export type OrgLoginResult = { ok: true } | { ok: false; error: string };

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
  if (result.data.status !== "AUTHENTICATED") {
    // This page signs in with a password only; codes and address checks are finished in the tenant's own app.
    return { ok: false, error: "This account has a sign-in step to finish first. Sign in from your app." };
  }

  const cookieStore = await cookies();
  cookieStore.set(ORG_ACCESS_COOKIE, result.data.accessToken, orgCookieOptions);
  cookieStore.set(ORG_REFRESH_COOKIE, result.data.refreshToken, orgCookieOptions);

  redirect(`/org/${platformSlug}/${organisationId}/profile`);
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
