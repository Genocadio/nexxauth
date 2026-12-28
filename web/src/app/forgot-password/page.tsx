"use client";

import { Suspense, useState, type ReactNode } from "react";
import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { Loader2 } from "lucide-react";
import { toast } from "sonner";
import { authApi } from "@/api/auth";
import { AuthShell } from "@/components/auth/auth-shell";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { FormField } from "@/components/shared/form-field";
import { usePlatformAuthOptions } from "@/hooks/use-auth";
import { useForm } from "@/hooks/use-form";
import { PLATFORM_PASSWORD } from "@/lib/constants";
import { passwordResetConfirmSchema, passwordResetRequestSchema } from "@/lib/validation";
import { getErrorMessage } from "@/types/errors";

export default function ForgotPasswordPage() {
  return (
    <Suspense fallback={null}>
      <ForgotPassword />
    </Suspense>
  );
}

/**
 * Console password reset: the account's email gets a 6-digit code, which,
 * with a new password, replaces the old one and ends every session. Offered
 * only while NexxNotify can send email.
 */
function ForgotPassword() {
  const params = useSearchParams();
  const options = usePlatformAuthOptions();
  const [sentTo, setSentTo] = useState<string | null>(null);

  const footer = (
    <>
      Remembered it?{" "}
      <Link href="/login" className="font-medium text-primary hover:underline">
        Sign in
      </Link>
    </>
  );

  if (options.isLoading) return null;
  if (!options.data?.passwordReset) {
    return (
      <AuthShell title="Password reset is not available" subtitle="This server cannot send email yet." footer={footer}>
        <p className="text-sm text-muted-foreground">
          Ask the system owner to set up an email provider in NexxNotify, or ask a super user of your platform for
          help.
        </p>
      </AuthShell>
    );
  }

  return sentTo ? (
    <ChooseNewPassword email={sentTo} onBack={() => setSentTo(null)} footer={footer} />
  ) : (
    <RequestCode initialEmail={params.get("email") ?? ""} onSent={setSentTo} footer={footer} />
  );
}

function RequestCode({
  initialEmail,
  onSent,
  footer,
}: {
  initialEmail: string;
  onSent: (email: string) => void;
  footer: ReactNode;
}) {
  const [sending, setSending] = useState(false);
  const form = useForm(passwordResetRequestSchema, { email: initialEmail });
  return (
    <AuthShell
      title="Reset your password"
      subtitle="We'll email you a 6-digit code to choose a new password."
      footer={footer}
    >
      <form
        onSubmit={form.handleSubmit(async (data) => {
          setSending(true);
          try {
            await authApi.requestPasswordReset({ email: data.email });
            onSent(data.email);
          } finally {
            setSending(false);
          }
        })}
        className="space-y-4"
      >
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
        {form.submitError ? (
          <p className="rounded-md bg-destructive/10 px-3 py-2 text-sm text-destructive">{form.submitError}</p>
        ) : null}
        <Button type="submit" className="w-full" disabled={sending}>
          {sending ? <Loader2 className="animate-spin" /> : null}
          Email me a code
        </Button>
      </form>
    </AuthShell>
  );
}

function ChooseNewPassword({
  email,
  onBack,
  footer,
}: {
  email: string;
  onBack: () => void;
  footer: ReactNode;
}) {
  const router = useRouter();
  const [saving, setSaving] = useState(false);
  const [resending, setResending] = useState(false);
  const form = useForm(passwordResetConfirmSchema, { code: "", newPassword: "", confirm: "" });

  const resend = async () => {
    setResending(true);
    try {
      await authApi.requestPasswordReset({ email });
      toast.success("If an account uses that email, a new code is on its way");
    } catch (error) {
      toast.error(getErrorMessage(error));
    } finally {
      setResending(false);
    }
  };

  return (
    <AuthShell
      title="Choose a new password"
      subtitle={`If an account uses ${email}, we emailed it a 6-digit code. It expires in 10 minutes.`}
      footer={footer}
    >
      <form
        onSubmit={form.handleSubmit(async (data) => {
          setSaving(true);
          try {
            await authApi.confirmPasswordReset({ email, code: data.code, newPassword: data.newPassword });
            toast.success("Password changed. Sign in with your new password.");
            router.replace(`/login?email=${encodeURIComponent(email)}`);
          } finally {
            setSaving(false);
          }
        })}
        className="space-y-4"
      >
        <FormField label="Code" htmlFor="code" error={form.errors.code}>
          <Input
            id="code"
            inputMode="numeric"
            autoComplete="one-time-code"
            maxLength={6}
            autoFocus
            placeholder="123456"
            className="text-center font-mono text-lg tracking-[0.5em]"
            value={form.values.code}
            onChange={(e) => form.setValue("code", e.target.value.replace(/\D/g, ""))}
          />
        </FormField>
        <FormField
          label="New password"
          htmlFor="newPassword"
          error={form.errors.newPassword}
          hint={`At least ${PLATFORM_PASSWORD.min} characters`}
        >
          <Input
            id="newPassword"
            type="password"
            autoComplete="new-password"
            value={form.values.newPassword}
            onChange={(e) => form.setValue("newPassword", e.target.value)}
          />
        </FormField>
        <FormField label="Confirm new password" htmlFor="confirm" error={form.errors.confirm}>
          <Input
            id="confirm"
            type="password"
            autoComplete="new-password"
            value={form.values.confirm}
            onChange={(e) => form.setValue("confirm", e.target.value)}
          />
        </FormField>
        {form.submitError ? (
          <p className="rounded-md bg-destructive/10 px-3 py-2 text-sm text-destructive">{form.submitError}</p>
        ) : null}
        <Button type="submit" className="w-full" disabled={saving}>
          {saving ? <Loader2 className="animate-spin" /> : null}
          Set new password
        </Button>
      </form>
      <div className="mt-4 flex items-center justify-between text-sm">
        <Button type="button" variant="link" className="h-auto p-0" onClick={onBack}>
          Use another email
        </Button>
        <Button type="button" variant="link" className="h-auto p-0" disabled={resending} onClick={resend}>
          Send a new code
        </Button>
      </div>
    </AuthShell>
  );
}
