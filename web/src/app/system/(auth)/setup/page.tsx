"use client";

import { useState, useSyncExternalStore } from "react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { Loader2 } from "lucide-react";
import { systemApi } from "@/api/system";
import { SystemAuthShell } from "@/components/system/system-auth-shell";
import { FormField } from "@/components/shared/form-field";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { useForm } from "@/hooks/use-form";
import { systemSetupSchema } from "@/lib/validation";

/** The token travels in the URL fragment (never sent to a server); read it on the client only. */
function useSetupToken(): string | null {
  return useSyncExternalStore(
    () => () => {},
    () => new URLSearchParams(window.location.hash.slice(1)).get("token"),
    () => null,
  );
}

/** First-time setup: the link from the server log lets the owner choose a password, once. */
export default function SystemSetupPage() {
  const router = useRouter();
  const token = useSetupToken();
  const [pending, setPending] = useState(false);
  const form = useForm(systemSetupSchema, { password: "", confirm: "" });

  const submit = form.handleSubmit(async (data) => {
    if (!token) return;
    setPending(true);
    try {
      await systemApi.setUp(token, data.password);
      // Drop the used token from the address bar and history.
      window.history.replaceState(null, "", "/system/setup");
      router.replace("/system");
    } finally {
      setPending(false);
    }
  });

  return (
    <SystemAuthShell title="Set up the system owner" subtitle="Choose the password for the owner account. The link works once.">
      {token === null ? (
        <p className="text-sm text-muted-foreground">
          This page needs the setup link from the server log. Already set up?{" "}
          <Link href="/system/sign-in" className="font-medium text-primary hover:underline">Sign in</Link>.
        </p>
      ) : (
        <form onSubmit={submit} className="space-y-4">
          <FormField label="New password" htmlFor="password" error={form.errors.password}>
            <Input id="password" type="password" autoComplete="new-password" value={form.values.password}
              onChange={(e) => form.setValue("password", e.target.value)} />
          </FormField>
          <FormField label="Repeat it" htmlFor="confirm" error={form.errors.confirm}>
            <Input id="confirm" type="password" autoComplete="new-password" value={form.values.confirm}
              onChange={(e) => form.setValue("confirm", e.target.value)} />
          </FormField>
          {form.submitError ? (
            <p className="rounded-md bg-destructive/10 px-3 py-2 text-sm text-destructive">{form.submitError}</p>
          ) : null}
          <Button type="submit" className="w-full" disabled={pending}>
            {pending ? <Loader2 className="animate-spin" /> : null}
            Save password and continue
          </Button>
        </form>
      )}
    </SystemAuthShell>
  );
}
