"use client";

import { useEffect, useState } from "react";
import { Loader2, MailCheck } from "lucide-react";
import { toast } from "sonner";
import { authApi } from "@/api/auth";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { FormField } from "@/components/shared/form-field";
import { useVerifyEmail } from "@/hooks/use-auth";
import { useForm } from "@/hooks/use-form";
import { emailCodeSchema } from "@/lib/validation";
import type { EmailVerificationPending } from "@/types/api";
import { getErrorMessage } from "@/types/errors";

/** Whole seconds left until {@code deadline} (epoch ms), ticking once a second. */
function useSecondsUntil(deadline: number) {
  const [now, setNow] = useState(() => Date.now());
  useEffect(() => {
    const timer = setInterval(() => setNow(Date.now()), 1000);
    return () => clearInterval(timer);
  }, []);
  return Math.max(0, Math.ceil((deadline - now) / 1000));
}

const resendDeadline = (pending: EmailVerificationPending) => Date.now() + pending.resendInSeconds * 1000;

interface EmailCodeStepProps {
  pending: EmailVerificationPending;
  /** Where the session continues once the code is accepted. */
  next?: string;
  /** Leaves the step, back to the sign-in or sign-up form. */
  onBack: () => void;
}

/**
 * The code a console sign-in or sign-up waits for: the account's email must
 * be proved before its first session. Asks for the 6-digit code and can send
 * a new one once the resend wait is over.
 */
export function EmailCodeStep({ pending: initial, next, onBack }: EmailCodeStepProps) {
  const [pending, setPending] = useState(initial);
  const [resendAt, setResendAt] = useState(() => resendDeadline(initial));
  const [resending, setResending] = useState(false);
  const verify = useVerifyEmail(next);
  const resendIn = useSecondsUntil(resendAt);
  const form = useForm(emailCodeSchema, { code: "" });

  const resend = async () => {
    setResending(true);
    try {
      const fresh = await authApi.resendEmailVerification({ ticket: pending.ticket });
      setPending(fresh);
      setResendAt(resendDeadline(fresh));
      form.reset({ code: "" });
      toast.success(`A new code is on its way to ${pending.maskedEmail}`);
    } catch (error) {
      toast.error(getErrorMessage(error));
    } finally {
      setResending(false);
    }
  };

  return (
    <div className="space-y-4">
      <div className="flex items-start gap-3 rounded-md border bg-muted/40 px-3 py-3 text-sm">
        <MailCheck className="mt-0.5 h-4 w-4 shrink-0 text-primary" />
        <p>
          We emailed a 6-digit code to <span className="font-medium">{pending.maskedEmail}</span>. Enter it to
          {pending.reason === "SIGN_IN_CODE" ? " finish signing in (two-step sign-in is on for this account)." : " verify your email and continue."}{" "}
          It expires in {Math.round(pending.expiresInSeconds / 60)} minutes.
        </p>
      </div>
      <form
        onSubmit={form.handleSubmit((data) => verify.mutateAsync({ ticket: pending.ticket, code: data.code }))}
        className="space-y-4"
      >
        <FormField label="Verification code" htmlFor="code" error={form.errors.code}>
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
        {form.submitError ? (
          <p className="rounded-md bg-destructive/10 px-3 py-2 text-sm text-destructive">{form.submitError}</p>
        ) : null}
        <Button type="submit" className="w-full" disabled={verify.isPending}>
          {verify.isPending ? <Loader2 className="animate-spin" /> : null}
          Verify and continue
        </Button>
      </form>
      <div className="flex items-center justify-between text-sm">
        <Button type="button" variant="link" className="h-auto p-0" onClick={onBack}>
          Back
        </Button>
        <Button
          type="button"
          variant="link"
          className="h-auto p-0"
          disabled={resendIn > 0 || resending}
          onClick={resend}
        >
          {resendIn > 0 ? `Send a new code in ${resendIn}s` : "Send a new code"}
        </Button>
      </div>
    </div>
  );
}
