"use client";

import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useRouter } from "next/navigation";
import { toast } from "sonner";
import { authApi } from "@/api/auth";
import { invitationApi, platformApi } from "@/api/platform";
import {
  clearPlatformSession,
  setActivePlatform,
  setPlatformSession,
  setPlatformUser,
  type PlatformSession,
} from "@/store/authSlice";
import { useAppDispatch, useAppSelector, selectPlatformSession } from "@/store/store";
import { getErrorMessage } from "@/types/errors";
import { queryKeys } from "@/lib/query-keys";
import type {
  AuthResponse,
  AuthenticatorChallenge,
  EmailVerificationPending,
  PlatformSignInResponse,
} from "@/types/api";
import type {
  CreatePlatformRequest,
  AuthenticatorSignInRequest,
  EmailVerificationCodeRequest,
  LoginRequest,
  RegisterRequest,
} from "@/types/requests";

// ---------------------------------------------------------------------------
// Platform auth (console). The org portal authenticates server-side instead —
// see app/org/.../actions.ts.
// ---------------------------------------------------------------------------

/** A same-site path to continue to after signing in (e.g. an invitation
 * link); anything else — absolute or protocol-relative URLs — is ignored. */
export function safeNextPath(next: string | null | undefined): string | undefined {
  return next && next.startsWith("/") && !next.startsWith("//") ? next : undefined;
}

/** Where a fresh session goes: the requested page, else the console, or the
 * "create your first platform" step for an account without one. */
function landingFor(data: AuthResponse, next?: string): string {
  return next ?? (data.user.platforms.length > 0 ? "/console" : "/start");
}

/**
 * The session a sign-in answered with, or null when it waits for an email
 * code ({@link PlatformSignInResponse.emailVerification}).
 */
export function sessionOf(data: PlatformSignInResponse): AuthResponse | null {
  if (!data.accessToken || !data.refreshToken || !data.user) return null;
  return {
    accessToken: data.accessToken,
    refreshToken: data.refreshToken,
    tokenType: data.tokenType ?? "Bearer",
    expiresInSeconds: data.expiresInSeconds,
    user: data.user,
  };
}

/** Stores a fresh session and continues to where it should land. */
function useStartSession(next?: string) {
  const dispatch = useAppDispatch();
  const router = useRouter();
  return (data: AuthResponse, message: string) => {
    const session: PlatformSession = { ...data, loginAt: Date.now() };
    dispatch(setPlatformSession(session));
    toast.success(message);
    router.replace(landingFor(data, next));
  };
}

/**
 * Signs in. An account that has not proved its email (while NexxNotify can
 * send email) gets no session yet: {@code onVerify} receives the pending
 * verification, finished with {@link useVerifyEmail}.
 */
export function usePlatformLogin(
  next?: string,
  onVerify?: (pending: EmailVerificationPending) => void,
  onAuthenticator?: (challenge: AuthenticatorChallenge) => void,
) {
  const start = useStartSession(next);
  return useMutation({
    mutationFn: (body: LoginRequest) => authApi.login(body),
    onSuccess: (data) => {
      const session = sessionOf(data);
      if (session) start(session, `Welcome back, ${session.user.firstName}`);
      else if (data.authenticator) onAuthenticator?.(data.authenticator);
      else if (data.emailVerification) onVerify?.(data.emailVerification);
    },
    // Errors are shown inline by the login form — no duplicate toast.
  });
}

/** Signs up; like {@link usePlatformLogin}, the email may need its code first. */
export function usePlatformRegister(next?: string, onVerify?: (pending: EmailVerificationPending) => void) {
  const start = useStartSession(next);
  return useMutation({
    mutationFn: (body: RegisterRequest) => authApi.register(body),
    onSuccess: (data) => {
      const session = sessionOf(data);
      if (session) start(session, "Account created");
      else if (data.emailVerification) onVerify?.(data.emailVerification);
    },
    // Errors are shown inline by the register form — no duplicate toast.
  });
}

/** Finishes a sign-in with the emailed code; the session starts on success. */
export function useVerifyEmail(next?: string) {
  const start = useStartSession(next);
  return useMutation({
    mutationFn: (body: EmailVerificationCodeRequest) => authApi.verifyEmail(body),
    onSuccess: (data) => start(data, "Email verified"),
    // Errors are shown inline by the code form.
  });
}

/** Finishes a sign-in with the authenticator app's code (or a recovery code). */
export function useVerifyAuthenticator(next?: string) {
  const start = useStartSession(next);
  return useMutation({
    mutationFn: (body: AuthenticatorSignInRequest) => authApi.verifyAuthenticator(body),
    onSuccess: (data) => start(data, `Welcome back, ${data.user.firstName}`),
    // Errors are shown inline by the code form.
  });
}

/** Whether the sign-in pages offer email verification and "Forgot password". */
export function usePlatformAuthOptions() {
  return useQuery({
    queryKey: queryKeys.platformAuthOptions,
    queryFn: () => authApi.options(),
    staleTime: 60_000,
  });
}

/**
 * Re-reads the account (its platform list changed), optionally switches the
 * console to {@code activeSlug}, and drops cached platform data so every page
 * refetches for the platform now in use.
 */
function useReloadAccount() {
  const dispatch = useAppDispatch();
  const qc = useQueryClient();
  return async (activeSlug?: string) => {
    const me = await authApi.me();
    dispatch(setPlatformUser(me));
    if (activeSlug) dispatch(setActivePlatform(activeSlug));
    qc.clear();
    return me;
  };
}

/** Creates a platform; the account becomes its super user and starts its onboarding. */
export function useCreatePlatform() {
  const reload = useReloadAccount();
  const router = useRouter();
  return useMutation({
    mutationFn: async (body: CreatePlatformRequest) => {
      const platform = await platformApi.create(body);
      await reload(platform.slug);
      return platform;
    },
    onSuccess: (platform) => {
      toast.success(`Platform "${platform.name}" created`);
      // A fresh platform starts with the onboarding wizard, which sets up the
      // first organisation (identifiers, fields, auth, sessions, client).
      router.replace(`/console/onboarding/${platform.slug}`);
    },
    // Errors are shown inline by the form — no duplicate toast.
  });
}

/** Moves the console to another of the account's platforms. */
export function useSwitchPlatform() {
  const dispatch = useAppDispatch();
  const qc = useQueryClient();
  const router = useRouter();
  return (slug: string) => {
    dispatch(setActivePlatform(slug));
    qc.clear();
    router.push("/console/organisations");
  };
}

export function useAcceptInvitation(token: string) {
  const reload = useReloadAccount();
  const router = useRouter();
  return useMutation({
    mutationFn: async () => {
      const membership = await invitationApi.accept(token);
      await reload(membership.slug);
      return membership;
    },
    onSuccess: (membership) => {
      toast.success(`You joined ${membership.name}`);
      router.replace("/console/welcome");
    },
    onError: (error) => toast.error(getErrorMessage(error)),
  });
}

export function useDeclineInvitation(token: string) {
  const session = useAppSelector(selectPlatformSession);
  const router = useRouter();
  return useMutation({
    mutationFn: () => invitationApi.decline(token),
    onSuccess: () => {
      toast.success("Invitation declined");
      router.replace(session?.user.platforms.length ? "/console" : "/start");
    },
    onError: (error) => toast.error(getErrorMessage(error)),
  });
}

/** Leaves the platform the console is working in. */
export function useLeavePlatform(slug: string) {
  const reload = useReloadAccount();
  const router = useRouter();
  return useMutation({
    mutationFn: async () => {
      await platformApi.leave(slug);
      return reload();
    },
    onSuccess: (me) => {
      toast.success("You left the platform");
      router.replace(me.platforms.length > 0 ? "/console" : "/start");
    },
    onError: (error) => toast.error(getErrorMessage(error)),
  });
}

/** Signs out, then goes to {@code redirectTo} (the login page by default). */
export function usePlatformLogout(redirectTo = "/login") {
  const dispatch = useAppDispatch();
  const router = useRouter();
  const session = useAppSelector(selectPlatformSession);
  return useMutation({
    mutationFn: () => {
      const refreshToken = session?.refreshToken;
      return refreshToken
        ? authApi.logout({ refreshToken }).catch(() => undefined)
        : Promise.resolve();
    },
    onSuccess: () => {
      dispatch(clearPlatformSession());
      toast.success("Signed out");
      // The console auth guard also sends signed-out users to /login, so go
      // there directly instead of racing it to the landing page.
      router.replace(redirectTo);
    },
    onError: (error) => toast.error(getErrorMessage(error)),
  });
}
