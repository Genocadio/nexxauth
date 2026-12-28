"use client";

import { Loader2 } from "lucide-react";
import { useState } from "react";
import { confirmOrgSignInCode, loginOrg } from "@/app/org/[platformSlug]/[organisationId]/actions";
import { FormField } from "@/components/shared/form-field";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { useForm } from "@/hooks/use-form";
import { orgLoginSchema } from "@/lib/validation";

interface OrgLoginFormProps {
  platformSlug: string;
  organisationId: number;
}

/**
 * The org portal login form. Submits through the `loginOrg` server action,
 * which authenticates server-side, sets the httpOnly session cookies and
 * redirects to the profile. Errors are returned to the form and shown inline.
 */
export function OrgLoginForm({ platformSlug, organisationId }: OrgLoginFormProps) {
  const form = useForm(orgLoginSchema, { identifier: "", password: "" });
  const [pending, setPending] = useState(false);
  // Set once the password is right and a code was sent: says where.
  const [codeMessage, setCodeMessage] = useState<string | null>(null);

  const submit = async (values: { identifier: string; password: string }) => {
    setPending(true);
    try {
      const result = await loginOrg({ platformSlug, organisationId, ...values });
      // On success the action redirects to the profile — nothing to do here.
      if (result.ok) return;
      if ("codeSent" in result) {
        form.setSubmitError(null);
        setCodeMessage(result.message);
      } else {
        form.setSubmitError(result.error);
      }
    } finally {
      setPending(false);
    }
  };

  if (codeMessage) {
    return (
      <OrgCodeStep
        platformSlug={platformSlug}
        organisationId={organisationId}
        message={codeMessage}
        onBack={() => setCodeMessage(null)}
      />
    );
  }

  return (
    <form onSubmit={form.handleSubmit(submit)} className="space-y-4">
      <FormField
        label="Identifier"
        htmlFor="org-identifier"
        error={form.errors.identifier}
        hint="Your username, email or a login-enabled field value"
      >
        <Input
          id="org-identifier"
          autoComplete="username"
          value={form.values.identifier}
          onChange={(e) => form.setValue("identifier", e.target.value)}
        />
      </FormField>
      <FormField label="Password" htmlFor="org-password" error={form.errors.password}>
        <Input
          id="org-password"
          type="password"
          autoComplete="current-password"
          value={form.values.password}
          onChange={(e) => form.setValue("password", e.target.value)}
        />
      </FormField>
      {form.submitError ? (
        <p className="rounded-md bg-destructive/10 px-3 py-2 text-sm text-destructive">
          {form.submitError}
        </p>
      ) : null}
      <Button type="submit" className="w-full" disabled={pending}>
        {pending ? <Loader2 className="animate-spin" /> : null}
        Sign in
      </Button>
    </form>
  );
}

/** Two-step sign-in: the code sent to the user, checked by the server action. */
function OrgCodeStep({
  platformSlug,
  organisationId,
  message,
  onBack,
}: OrgLoginFormProps & { message: string; onBack: () => void }) {
  const [code, setCode] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [pending, setPending] = useState(false);

  const submit = async () => {
    setPending(true);
    setError(null);
    try {
      const result = await confirmOrgSignInCode(platformSlug, organisationId, code);
      if (!result.ok) setError("codeSent" in result ? result.message : result.error);
    } finally {
      setPending(false);
    }
  };

  return (
    <form
      onSubmit={(e) => {
        e.preventDefault();
        if (code.trim()) void submit();
      }}
      className="space-y-4"
    >
      <p className="rounded-md border bg-muted/40 px-3 py-3 text-sm">{message}</p>
      <FormField label="Code" htmlFor="org-code">
        <Input
          id="org-code"
          inputMode="numeric"
          autoComplete="one-time-code"
          autoFocus
          value={code}
          onChange={(e) => setCode(e.target.value.replace(/\D/g, "").slice(0, 10))}
        />
      </FormField>
      {error ? <p className="rounded-md bg-destructive/10 px-3 py-2 text-sm text-destructive">{error}</p> : null}
      <Button type="submit" className="w-full" disabled={pending || !code.trim()}>
        {pending ? <Loader2 className="animate-spin" /> : null}
        Continue
      </Button>
      <Button type="button" variant="ghost" className="w-full" disabled={pending} onClick={onBack}>
        Start again
      </Button>
    </form>
  );
}
