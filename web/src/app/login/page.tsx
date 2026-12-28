"use client";

import { Suspense, useEffect, useState } from "react";
import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { Loader2 } from "lucide-react";
import { AuthShell } from "@/components/auth/auth-shell";
import { AuthenticatorCodeStep } from "@/components/auth/authenticator-code-step";
import { EmailCodeStep } from "@/components/auth/email-code-step";
import { InviteeProgress } from "@/components/setup/journey-progress";
import { isInvitationReturn } from "@/lib/setup-journey";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { FormField } from "@/components/shared/form-field";
import { useIsClient } from "@/hooks/use-is-client";
import { safeNextPath, usePlatformAuthOptions, usePlatformLogin } from "@/hooks/use-auth";
import { useForm } from "@/hooks/use-form";
import { loginSchema } from "@/lib/validation";
import { selectPlatformSession, useAppSelector } from "@/store/store";
import type { AuthenticatorChallenge, EmailVerificationPending } from "@/types/api";

export default function LoginPage() {
  return (
    <Suspense fallback={null}>
      <LoginForm />
    </Suspense>
  );
}

/** Console sign-in; `?next=/invite/…` returns to an invitation link afterwards. */
function LoginForm() {
  const params = useSearchParams();
  const next = safeNextPath(params.get("next"));
  const [pending, setPending] = useState<EmailVerificationPending | null>(null);
  const [challenge, setChallenge] = useState<AuthenticatorChallenge | null>(null);
  const login = usePlatformLogin(next, setPending, setChallenge);
  // "Forgot password?" is offered only while NexxNotify can email the reset code.
  const options = usePlatformAuthOptions();
  const router = useRouter();
  const session = useAppSelector(selectPlatformSession);
  const mounted = useIsClient();

  const form = useForm(loginSchema, { email: params.get("email") ?? "", password: "" });

  useEffect(() => {
    if (mounted && session) router.replace(next ?? "/console");
  }, [mounted, session, router, next]);

  if (!mounted || session) return null;

  if (challenge) {
    return (
      <AuthShell
        progress={isInvitationReturn(next) ? <InviteeProgress current="Account" /> : undefined}
        title="Two-step sign-in"
        subtitle="Your password was right. One more step."
      >
        <AuthenticatorCodeStep challenge={challenge} next={next} onBack={() => setChallenge(null)} />
      </AuthShell>
    );
  }

  if (pending) {
    return (
      <AuthShell
        progress={isInvitationReturn(next) ? <InviteeProgress current="Account" /> : undefined}
        title="Verify your email"
        subtitle="Your account needs a verified email before you can sign in."
      >
        <EmailCodeStep pending={pending} next={next} onBack={() => setPending(null)} />
      </AuthShell>
    );
  }

  return (
    <AuthShell
      progress={isInvitationReturn(next) ? <InviteeProgress current="Account" /> : undefined}
      title="Sign in to your platform"
      subtitle="Manage your platform, organisations and security policies."
      footer={
        <>
          New here?{" "}
          <Link
            href={next ? `/register?next=${encodeURIComponent(next)}` : "/register"}
            className="font-medium text-primary hover:underline"
          >
            Create an account
          </Link>
        </>
      }
    >
      <form onSubmit={form.handleSubmit((data) => login.mutateAsync(data))} className="space-y-4">
        <FormField label="Email" htmlFor="email" error={form.errors.email}>
          <Input
            id="email"
            type="email"
            autoComplete="email"
            placeholder="you@company.com"
            value={form.values.email}
            onChange={(e) => form.setValue("email", e.target.value)}
          />
        </FormField>
        <FormField
          label="Password"
          htmlFor="password"
          error={form.errors.password}
          action={
            options.data?.passwordReset ? (
              <Link
                href={`/forgot-password${form.values.email ? `?email=${encodeURIComponent(form.values.email)}` : ""}`}
                className="text-xs font-medium text-primary hover:underline"
              >
                Forgot password?
              </Link>
            ) : undefined
          }
        >
          <Input
            id="password"
            type="password"
            autoComplete="current-password"
            placeholder="••••••••"
            value={form.values.password}
            onChange={(e) => form.setValue("password", e.target.value)}
          />
        </FormField>
        {form.submitError ? (
          <p className="rounded-md bg-destructive/10 px-3 py-2 text-sm text-destructive">
            {form.submitError}
          </p>
        ) : null}
        <Button type="submit" className="w-full" disabled={login.isPending}>
          {login.isPending ? <Loader2 className="animate-spin" /> : null}
          Sign in
        </Button>
      </form>
    </AuthShell>
  );
}
