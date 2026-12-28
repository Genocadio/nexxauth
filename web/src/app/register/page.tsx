"use client";

import { Suspense, useEffect, useState } from "react";
import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { Loader2 } from "lucide-react";
import { AuthShell } from "@/components/auth/auth-shell";
import { EmailCodeStep } from "@/components/auth/email-code-step";
import { InviteeProgress, OwnerProgress } from "@/components/setup/journey-progress";
import { isInvitationReturn } from "@/lib/setup-journey";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { FormField } from "@/components/shared/form-field";
import { useIsClient } from "@/hooks/use-is-client";
import { safeNextPath, usePlatformRegister } from "@/hooks/use-auth";
import { useForm } from "@/hooks/use-form";
import { registerSchema } from "@/lib/validation";
import { selectPlatformSession, useAppSelector } from "@/store/store";
import type { EmailVerificationPending } from "@/types/api";

export default function RegisterPage() {
  return (
    <Suspense fallback={null}>
      <RegisterForm />
    </Suspense>
  );
}

/**
 * Step one of joining the console: an account. Its platform is created next
 * (/start) — or, coming from an invitation link (`?email=…&next=/invite/…`),
 * it joins the inviting platform, signed up with the invited email.
 */
function RegisterForm() {
  const params = useSearchParams();
  const next = safeNextPath(params.get("next"));
  const invitedEmail = params.get("email") ?? "";
  const [pending, setPending] = useState<EmailVerificationPending | null>(null);
  const register = usePlatformRegister(next, setPending);
  const router = useRouter();
  const session = useAppSelector(selectPlatformSession);
  const mounted = useIsClient();

  const form = useForm(registerSchema, {
    firstName: "",
    lastName: "",
    email: invitedEmail,
    password: "",
    phone: "",
  });

  // Set synchronously on submit: after a successful register the session
  // appears in the store, and the bounce-below must not fight the redirect
  // fired by the register mutation's onSuccess.
  const [submitted, setSubmitted] = useState(false);

  useEffect(() => {
    // Already signed in (e.g. a returning user visiting /register): continue.
    if (mounted && session && !submitted) router.replace(next ?? "/console");
  }, [mounted, session, router, submitted, next]);

  if (!mounted || session) return null;

  const loginHref = next ? `/login?next=${encodeURIComponent(next)}` : "/login";
  if (pending) {
    return (
      <AuthShell
        progress={isInvitationReturn(next) ? <InviteeProgress current="Account" /> : <OwnerProgress current="Account" />}
        title="Verify your email"
        subtitle="Your account is created. Prove your email to start using it."
      >
        <EmailCodeStep
          pending={pending}
          next={next}
          onBack={() => router.replace(`${loginHref}${loginHref.includes("?") ? "&" : "?"}email=${encodeURIComponent(form.values.email)}`)}
        />
      </AuthShell>
    );
  }
  return (
    <AuthShell
      progress={isInvitationReturn(next) ? <InviteeProgress current="Account" /> : <OwnerProgress current="Account" />}
      title="Create your account"
      subtitle={invitedEmail
        ? "Sign up with the email you were invited at to join the platform."
        : "Next you create your platform — or join one you're invited to."}
      footer={
        <>
          Already have an account?{" "}
          <Link href={loginHref} className="font-medium text-primary hover:underline">
            Sign in
          </Link>
        </>
      }
    >
      <form
        onSubmit={form.handleSubmit((data) => {
          setSubmitted(true);
          return register.mutateAsync({
            firstName: data.firstName,
            lastName: data.lastName,
            email: data.email,
            password: data.password,
            phone: data.phone?.trim() || undefined,
          });
        })}
        className="space-y-4"
      >
        <div className="grid gap-4 sm:grid-cols-2">
          <FormField label="First name" htmlFor="firstName" error={form.errors.firstName}>
            <Input
              id="firstName"
              autoComplete="given-name"
              value={form.values.firstName}
              onChange={(e) => form.setValue("firstName", e.target.value)}
            />
          </FormField>
          <FormField label="Last name" htmlFor="lastName" error={form.errors.lastName}>
            <Input
              id="lastName"
              autoComplete="family-name"
              value={form.values.lastName}
              onChange={(e) => form.setValue("lastName", e.target.value)}
            />
          </FormField>
        </div>
        <FormField
          label="Work email"
          htmlFor="email"
          error={form.errors.email}
          hint={invitedEmail ? "The invitation can only be accepted with this email" : undefined}
        >
          <Input
            id="email"
            type="email"
            autoComplete="email"
            placeholder="you@company.com"
            value={form.values.email}
            readOnly={!!invitedEmail}
            onChange={(e) => form.setValue("email", e.target.value)}
          />
        </FormField>
        <div className="grid gap-4 sm:grid-cols-2">
          <FormField label="Password" htmlFor="password" error={form.errors.password} hint="At least 8 characters">
            <Input
              id="password"
              type="password"
              autoComplete="new-password"
              value={form.values.password}
              onChange={(e) => form.setValue("password", e.target.value)}
            />
          </FormField>
          <FormField label="Phone (optional)" htmlFor="phone" error={form.errors.phone}>
            <Input
              id="phone"
              autoComplete="tel"
              value={form.values.phone}
              onChange={(e) => form.setValue("phone", e.target.value)}
            />
          </FormField>
        </div>
        {form.submitError ? (
          <p className="rounded-md bg-destructive/10 px-3 py-2 text-sm text-destructive">
            {form.submitError}
          </p>
        ) : null}
        <Button type="submit" className="w-full" disabled={register.isPending}>
          {register.isPending ? <Loader2 className="animate-spin" /> : null}
          Create account
        </Button>
      </form>
    </AuthShell>
  );
}
