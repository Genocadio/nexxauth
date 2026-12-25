"use client";

import { Mail } from "lucide-react";
import { ErrorState } from "@/components/shared/error-state";
import { TableSkeleton } from "@/components/shared/loading";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Label } from "@/components/ui/label";
import { Switch } from "@/components/ui/switch";
import { useUpdateOrganisation } from "@/hooks/mutations";
import { useOrganisation } from "@/hooks/queries";
import type { OrgSettingsTabProps } from "./types";

// ---------------------------------------------------------------------------
// Auth: Identifiers
// ---------------------------------------------------------------------------

export function IdentifiersCard({ platformSlug, organisationId }: OrgSettingsTabProps) {
  const org = useOrganisation(organisationId);
  const update = useUpdateOrganisation(platformSlug, organisationId);

  if (org.isLoading) return <TableSkeleton rows={3} columns={3} />;
  if (org.isError || !org.data)
    return <ErrorState error={org.error ?? new Error("Organisation not found")} onRetry={() => org.refetch()} />;

  const data = org.data;

  const setFlag = (
    key: "emailRequired" | "usernameRequired" | "phoneRequired" | "emailCanLogin" | "usernameCanLogin" | "phoneCanLogin",
    value: boolean
  ) => {
    update
      .mutateAsync({
        emailRequired: key === "emailRequired" ? value : data.emailRequired,
        usernameRequired: key === "usernameRequired" ? value : data.usernameRequired,
        phoneRequired: key === "phoneRequired" ? value : data.phoneRequired,
        emailCanLogin: key === "emailCanLogin" ? value : data.emailCanLogin,
        usernameCanLogin: key === "usernameCanLogin" ? value : data.usernameCanLogin,
        phoneCanLogin: key === "phoneCanLogin" ? value : data.phoneCanLogin,
      })
      .catch(() => undefined);
  };

  const identifiers: { key: "email" | "username" | "phone"; label: string; hint: string }[] = [
    { key: "email", label: "Email", hint: "Normalized and unique per organisation" },
    { key: "username", label: "Username", hint: "Lowercased and unique per organisation" },
    { key: "phone", label: "Phone number", hint: "Normalized and unique per organisation" },
  ];

  return (
    <Card>
      <CardHeader>
        <CardTitle className="flex items-center gap-2 text-base">
          <Mail className="h-4 w-4 text-primary" /> Sign-in identifiers
        </CardTitle>
        <CardDescription>
          Which identifiers your users sign in with. Each can be required on new users and/or
          usable for login — at least one must be usable for login.
        </CardDescription>
      </CardHeader>
      <CardContent className="space-y-3">
        {identifiers.map(({ key, label, hint }) => (
          <div key={key} className="flex items-center justify-between gap-4 rounded-lg border p-3">
            <div>
              <Label className="text-sm font-medium">{label}</Label>
              <p className="text-xs text-muted-foreground">{hint}</p>
            </div>
            <div className="flex items-center gap-4">
              <label className="flex items-center gap-2 text-sm">
                <Switch
                  checked={data[`${key}Required`]}
                  disabled={update.isPending}
                  onCheckedChange={(checked) => setFlag(`${key}Required` as const, checked)}
                />
                Required
              </label>
              <label className="flex items-center gap-2 text-sm">
                <Switch
                  checked={data[`${key}CanLogin`]}
                  disabled={update.isPending}
                  onCheckedChange={(checked) => setFlag(`${key}CanLogin` as const, checked)}
                />
                Can log in
              </label>
            </div>
          </div>
        ))}
      </CardContent>
    </Card>
  );
}
