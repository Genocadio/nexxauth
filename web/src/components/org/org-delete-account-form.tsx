"use client";

import { Loader2, Trash2 } from "lucide-react";
import { useState } from "react";
import {
  deleteOrgAccount,
  requestOrgDeletionCode,
} from "@/app/org/[platformSlug]/[organisationId]/actions";
import { FormField } from "@/components/shared/form-field";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import type { VerificationChannel } from "@/types/enums";

interface OrgDeleteAccountFormProps {
  platformSlug: string;
  organisationId: number;
  /** Which delivery channels this user actually has an address for. */
  canUseEmail: boolean;
  canUseSms: boolean;
}

type Method = "password" | "email" | "sms";

/**
 * Self-service account deletion with re-authentication. A stolen access token
 * cannot delete the account on its own: the user must re-enter their password
 * or provide a one-time code delivered to one of their own addresses.
 */
export function OrgDeleteAccountForm({
  platformSlug,
  organisationId,
  canUseEmail,
  canUseSms,
}: OrgDeleteAccountFormProps) {
  const [open, setOpen] = useState(false);
  const [method, setMethod] = useState<Method>("password");
  const [confirmation, setConfirmation] = useState("");
  const [password, setPassword] = useState("");
  const [code, setCode] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [pending, setPending] = useState(false);

  const channel: VerificationChannel = method === "sms" ? "SMS" : "EMAIL";
  const confirmed = confirmation === "DELETE";

  async function sendCode() {
    setPending(true);
    setError(null);
    setNotice(null);
    try {
      const result = await requestOrgDeletionCode(platformSlug, organisationId, { channel });
      if (!result.ok) setError(result.error);
      else setNotice("A verification code has been sent to your address.");
    } finally {
      setPending(false);
    }
  }

  async function submit() {
    if (!confirmed) return;
    setPending(true);
    setError(null);
    try {
      const body =
        method === "password"
          ? { password }
          : { verificationCode: code, channel };
      const result = await deleteOrgAccount(platformSlug, organisationId, body);
      if (!result.ok) {
        setError(result.error);
        setPending(false);
      }
      // On success the server action redirects to the signed-out portal.
    } catch {
      setError("Could not delete the account. Please try again.");
      setPending(false);
    }
  }

  return (
    <section className="rounded-lg border border-destructive/30 bg-destructive/5 p-4">
      <div className="flex items-start justify-between gap-4">
        <div>
          <h2 className="text-sm font-semibold text-destructive">Delete my account</h2>
          <p className="mt-1 text-xs text-muted-foreground">
            Mark this account for deletion. Your data is kept for 30 days, during which an
            administrator can restore the account. After that it is permanently removed.
          </p>
        </div>
        <Button variant="outline" size="sm" onClick={() => setOpen((value) => !value)}>
          {open ? "Cancel" : "Delete account"}
        </Button>
      </div>

      {open ? (
        <div className="mt-4 space-y-4 border-t border-destructive/20 pt-4">
          <div className="flex flex-wrap gap-2">
            {(
              [
                ["password", "Password"],
                ["email", "Email code"],
                ["sms", "SMS code"],
              ] as const
            )
              .filter(([value]) => value !== "sms" || canUseSms)
              .filter(([value]) => value !== "email" || canUseEmail)
              .map(([value, label]) => (
                <Button
                  key={value}
                  type="button"
                  size="sm"
                  variant={method === value ? "default" : "outline"}
                  onClick={() => {
                    setMethod(value);
                    setError(null);
                    setNotice(null);
                  }}
                >
                  {label}
                </Button>
              ))}
          </div>

          {method === "password" ? (
            <FormField label="Current password" htmlFor="delete-password">
              <Input
                id="delete-password"
                type="password"
                autoComplete="current-password"
                value={password}
                onChange={(event) => setPassword(event.target.value)}
              />
            </FormField>
          ) : (
            <div className="space-y-2">
              <FormField label="Verification code" htmlFor="delete-code">
                <div className="flex gap-2">
                  <Input
                    id="delete-code"
                    inputMode="numeric"
                    value={code}
                    onChange={(event) => setCode(event.target.value)}
                  />
                  <Button type="button" variant="outline" disabled={pending} onClick={sendCode}>
                    Send code
                  </Button>
                </div>
              </FormField>
              {notice ? <p className="text-xs text-emerald-600">{notice}</p> : null}
            </div>
          )}

          <FormField
            label={`Type DELETE to confirm`}
            htmlFor="delete-confirmation"
            hint="This marks the account for deletion immediately."
          >
            <Input
              id="delete-confirmation"
              value={confirmation}
              onChange={(event) => setConfirmation(event.target.value)}
              placeholder="DELETE"
            />
          </FormField>

          {error ? <p className="text-sm text-destructive">{error}</p> : null}

          <Button
            variant="destructive"
            disabled={!confirmed || pending || (method === "password" ? !password : !code)}
            onClick={submit}
          >
            {pending ? <Loader2 className="animate-spin" /> : <Trash2 />}
            Delete my account
          </Button>
        </div>
      ) : null}
    </section>
  );
}
