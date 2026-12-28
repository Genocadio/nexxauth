"use client";

import { useState } from "react";
import { Loader2, ShieldCheck } from "lucide-react";
import { setOrgTwoFactor } from "@/app/org/[platformSlug]/[organisationId]/actions";
import { FormField } from "@/components/shared/form-field";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";

/**
 * The user's own two-step sign-in: a code at every password sign-in, sent to
 * their verified email or phone. Offered once one is verified; turning it off
 * is always possible. The current password confirms either.
 */
export function OrgTwoFactorCard({
  platformSlug,
  organisationId,
  enabled,
  canEnable,
}: {
  platformSlug: string;
  organisationId: number;
  enabled: boolean;
  canEnable: boolean;
}) {
  const [password, setPassword] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [pending, setPending] = useState(false);
  if (!enabled && !canEnable) return null;

  const submit = async () => {
    setPending(true);
    setError(null);
    const result = await setOrgTwoFactor(platformSlug, organisationId, !enabled, password);
    if (result.ok) {
      setPassword("");
    } else {
      setError(result.error);
    }
    setPending(false);
  };

  return (
    <Card>
      <CardHeader>
        <CardTitle className="flex items-center gap-2 text-base">
          <ShieldCheck className="h-4 w-4 text-primary" /> Two-step sign-in
          {enabled ? (
            <Badge variant="outline" className="border-success/30 bg-success/10 text-success">On</Badge>
          ) : null}
        </CardTitle>
        <CardDescription>
          {enabled
            ? "Every sign-in with your password also asks for a code sent to your verified email or phone."
            : "Ask for a code at every sign-in, so a stolen password alone cannot get into your account."}
        </CardDescription>
      </CardHeader>
      <CardContent>
        <form
          className="space-y-3"
          onSubmit={(e) => {
            e.preventDefault();
            if (password) void submit();
          }}
        >
          <FormField label="Current password" htmlFor="org-two-step-password" hint="Confirms the change">
            <Input
              id="org-two-step-password"
              type="password"
              autoComplete="current-password"
              value={password}
              onChange={(e) => setPassword(e.target.value)}
            />
          </FormField>
          {error ? <p className="rounded-md bg-destructive/10 px-3 py-2 text-sm text-destructive">{error}</p> : null}
          <div className="flex justify-end">
            <Button type="submit" disabled={pending || !password} variant={enabled ? "outline" : "default"} className="gap-2">
              {pending ? <Loader2 className="animate-spin" /> : null}
              {enabled ? "Turn off" : "Turn on"}
            </Button>
          </div>
        </form>
      </CardContent>
    </Card>
  );
}
