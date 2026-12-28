"use client";

import { useState } from "react";
import { KeyRound, Loader2, Smartphone } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { FormField } from "@/components/shared/form-field";
import { useVerifyAuthenticator } from "@/hooks/use-auth";
import type { AuthenticatorChallenge } from "@/types/api";
import { getErrorMessage } from "@/types/errors";

interface AuthenticatorCodeStepProps {
  challenge: AuthenticatorChallenge;
  /** Where the session continues once the code is accepted. */
  next?: string;
  /** Leaves the step, back to the sign-in form. */
  onBack: () => void;
}

/**
 * The second sign-in step of an account with an authenticator app: its
 * current 6-digit code, or one of the recovery codes when the phone is lost.
 */
export function AuthenticatorCodeStep({ challenge, next, onBack }: AuthenticatorCodeStepProps) {
  const [recovery, setRecovery] = useState(false);
  const [code, setCode] = useState("");
  const [error, setError] = useState<string | null>(null);
  const verify = useVerifyAuthenticator(next);

  const submit = async () => {
    setError(null);
    try {
      await verify.mutateAsync({ ticket: challenge.ticket, code });
    } catch (e) {
      setError(getErrorMessage(e));
      setCode("");
    }
  };

  const ready = recovery ? code.replace(/[\s-]/g, "").length === 10 : code.length === 6;

  return (
    <div className="space-y-4">
      <div className="flex items-start gap-3 rounded-md border bg-muted/40 px-3 py-3 text-sm">
        {recovery ? (
          <KeyRound className="mt-0.5 h-4 w-4 shrink-0 text-primary" />
        ) : (
          <Smartphone className="mt-0.5 h-4 w-4 shrink-0 text-primary" />
        )}
        <p>
          {recovery
            ? "Enter one of the recovery codes you saved when you set up the app. Each works once."
            : "Open your authenticator app and enter the 6-digit code it shows for NexxAuth."}
        </p>
      </div>
      <form
        onSubmit={(e) => {
          e.preventDefault();
          if (ready) void submit();
        }}
        className="space-y-4"
      >
        <FormField label={recovery ? "Recovery code" : "Code"} htmlFor="authenticator-code">
          <Input
            id="authenticator-code"
            inputMode={recovery ? "text" : "numeric"}
            autoComplete="one-time-code"
            maxLength={recovery ? 11 : 6}
            autoFocus
            placeholder={recovery ? "abcde-fghij" : "123456"}
            className="text-center font-mono text-lg tracking-[0.3em]"
            value={code}
            onChange={(e) => setCode(recovery ? e.target.value.trim() : e.target.value.replace(/\D/g, ""))}
          />
        </FormField>
        {error ? <p className="rounded-md bg-destructive/10 px-3 py-2 text-sm text-destructive">{error}</p> : null}
        <Button type="submit" className="w-full" disabled={verify.isPending || !ready}>
          {verify.isPending ? <Loader2 className="animate-spin" /> : null}
          Sign in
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
          onClick={() => {
            setRecovery(!recovery);
            setCode("");
            setError(null);
          }}
        >
          {recovery ? "Use the app instead" : "Use a recovery code"}
        </Button>
      </div>
    </div>
  );
}
