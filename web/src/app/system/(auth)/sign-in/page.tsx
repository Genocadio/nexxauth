"use client";

import { useState } from "react";
import { useRouter } from "next/navigation";
import { Loader2 } from "lucide-react";
import { systemApi } from "@/api/system";
import { SystemAuthShell } from "@/components/system/system-auth-shell";
import { FormField } from "@/components/shared/form-field";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { useForm } from "@/hooks/use-form";
import { loginSchema } from "@/lib/validation";

/** System owner sign-in. There is no sign-up: the owner account is created by the server. */
export default function SystemSignInPage() {
  const router = useRouter();
  const [pending, setPending] = useState(false);
  const form = useForm(loginSchema, { email: "", password: "" });

  const submit = form.handleSubmit(async (data) => {
    setPending(true);
    try {
      await systemApi.signIn(data.email, data.password);
      router.replace("/system");
    } finally {
      setPending(false);
    }
  });

  return (
    <SystemAuthShell title="System owner sign-in" subtitle="For the owner of this Nexxserve installation.">
      <form onSubmit={submit} className="space-y-4">
        <FormField label="Email" htmlFor="email" error={form.errors.email}>
          <Input id="email" type="email" autoComplete="username" value={form.values.email}
            onChange={(e) => form.setValue("email", e.target.value)} />
        </FormField>
        <FormField label="Password" htmlFor="password" error={form.errors.password}>
          <Input id="password" type="password" autoComplete="current-password" value={form.values.password}
            onChange={(e) => form.setValue("password", e.target.value)} />
        </FormField>
        {form.submitError ? (
          <p className="rounded-md bg-destructive/10 px-3 py-2 text-sm text-destructive">{form.submitError}</p>
        ) : null}
        <Button type="submit" className="w-full" disabled={pending}>
          {pending ? <Loader2 className="animate-spin" /> : null}
          Sign in
        </Button>
      </form>
    </SystemAuthShell>
  );
}
