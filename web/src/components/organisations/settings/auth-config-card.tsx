"use client";

import { useEffect, useState } from "react";
import { Check, KeyRound, Loader2, Pencil, RefreshCw, X } from "lucide-react";
import { ErrorState } from "@/components/shared/error-state";
import { FormField } from "@/components/shared/form-field";
import { TableSkeleton } from "@/components/shared/loading";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { Switch } from "@/components/ui/switch";
import { useUpdateOrgAuthConfig } from "@/hooks/mutations";
import { useOrgAuthConfig } from "@/hooks/queries";
import { useForm } from "@/hooks/use-form";
import { authConfigSchema } from "@/lib/validation";
import { z } from "zod";
import { toast } from "sonner";
import type { OrgSettingsTabProps } from "./types";
import { PasswordPolicySummary } from "./password-policy-summary";

// ---------------------------------------------------------------------------
// Auth: Password Policy
// ---------------------------------------------------------------------------

export function AuthConfigCard({ platformSlug, organisationId }: OrgSettingsTabProps) {
  const config = useOrgAuthConfig(organisationId);
  const update = useUpdateOrgAuthConfig(platformSlug, organisationId);
  const [isEditing, setIsEditing] = useState(false);

  const form = useForm(authConfigSchema, {
    authType: "PASSWORD",
    passwordEnabled: true,
    passwordMinLength: 6,
    passwordMaxLength: 72,
    passwordExpirationDays: 0,
    passwordHistoryCount: 0,
  } satisfies z.input<typeof authConfigSchema>);

  const hydrate = (data: typeof config.data) => {
    form.setValues({
      authType: data?.authType ?? "PASSWORD",
      passwordEnabled: data?.passwordEnabled ?? true,
      passwordMinLength: data?.passwordMinLength ?? 6,
      passwordMaxLength: data?.passwordMaxLength ?? 72,
      passwordExpirationDays: data?.passwordExpirationDays ?? 0,
      passwordHistoryCount: data?.passwordHistoryCount ?? 0,
    });
  };

  useEffect(() => {
    if (config.data) {
      hydrate(config.data);
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [config.data]);

  if (config.isLoading) return <TableSkeleton rows={4} columns={2} />;
  if (config.isError) return <ErrorState error={config.error} onRetry={() => config.refetch()} />;

  const current = config.data;
  const minLen = current?.passwordMinLength ?? 6;
  const maxLen = current?.passwordMaxLength ?? 72;
  const expiryDays = current?.passwordExpirationDays ?? 0;
  const historyCount = current?.passwordHistoryCount ?? 0;
  const passwordEnabled = current?.passwordEnabled ?? true;
  const authType = current?.authType ?? "PASSWORD";
  const isDefaultPolicy =
    passwordEnabled &&
    authType === "PASSWORD" &&
    minLen === 6 &&
    maxLen === 72 &&
    expiryDays === 0 &&
    historyCount === 0;

  const handleResetToDefault = () => {
    form.setValues({
      authType: "PASSWORD",
      passwordEnabled: true,
      passwordMinLength: 6,
      passwordMaxLength: 72,
      passwordExpirationDays: 0,
      passwordHistoryCount: 0,
    });
    toast.info("Reset to default policy (6–72 characters). Click 'Save changes' to apply.");
  };

  const handleCancel = () => {
    hydrate(config.data);
    setIsEditing(false);
  };

  const submit = async () => {
    const data = form.values;
    await update.mutateAsync({
      authType: data.authType,
      passwordEnabled: data.passwordEnabled,
      passwordMinLength: data.passwordMinLength,
      passwordMaxLength: data.passwordMaxLength,
      passwordExpirationDays: data.passwordExpirationDays,
      passwordHistoryCount: data.passwordHistoryCount,
    });
    setIsEditing(false);
  };

  return (
    <Card>
      <CardHeader>
        <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4">
          <div>
            <div className="flex items-center gap-2">
              <CardTitle className="flex items-center gap-2 text-base">
                <KeyRound className="h-4 w-4 text-primary" /> Password &amp; Authentication Policy
              </CardTitle>
              <Badge variant={isDefaultPolicy ? "outline" : "secondary"} className="text-xs">
                {isDefaultPolicy ? "Default (6+ chars)" : "Custom Policy"}
              </Badge>
            </div>
            <CardDescription className="mt-1">
              {isEditing
                ? "Edit sign-in credentials and password rules. Password length rules are enforced on new sign-ups and password changes — existing accounts can continue logging in with their current passwords."
                : "Current authentication and password requirements for new registrations and password updates. Existing passwords continue working on login."}
            </CardDescription>
          </div>
          <div className="flex items-center gap-2 shrink-0">
            {isEditing ? (
              <Button
                type="button"
                variant="outline"
                size="sm"
                onClick={handleResetToDefault}
                className="gap-1 text-xs"
              >
                <RefreshCw className="h-3 w-3" /> Reset default (6 chars)
              </Button>
            ) : (
              <Button
                type="button"
                size="sm"
                onClick={() => setIsEditing(true)}
                className="gap-1.5 text-xs"
              >
                <Pencil className="h-3.5 w-3.5" /> Edit Policy
              </Button>
            )}
          </div>
        </div>
      </CardHeader>
      <CardContent className="space-y-4">
        {!isEditing ? (
          <PasswordPolicySummary
            passwordEnabled={passwordEnabled}
            authType={authType}
            minLen={minLen}
            maxLen={maxLen}
            expiryDays={expiryDays}
            historyCount={historyCount}
          />
        ) : (
          /* Edit Mode */
          <form onSubmit={form.handleSubmit(() => submit())} className="space-y-4">
            <div className="space-y-3">
              {/* Password Enabled Switch */}
              <div className="flex items-center justify-between gap-4 rounded-lg border p-3.5 bg-muted/20">
                <div className="space-y-0.5">
                  <Label className="text-sm font-medium">Password Authentication</Label>
                  <p className="text-xs text-muted-foreground">
                    Allow users to sign in with a password. When disabled, sign-in is exclusively passwordless via OTP.
                  </p>
                </div>
                <Switch
                  checked={form.values.passwordEnabled}
                  onCheckedChange={(checked) => {
                    form.setValue("passwordEnabled", checked);
                    if (!checked && form.values.authType === "PASSWORD") {
                      form.setValue("authType", "OTP");
                    }
                  }}
                />
              </div>

              {/* Default Auth Method */}
              <div className="flex items-center justify-between gap-4 rounded-lg border p-3.5">
                <div className="space-y-0.5">
                  <Label className="text-sm font-medium">Default Authentication Method</Label>
                  <p className="text-xs text-muted-foreground">
                    Primary authentication flow assigned to new users in this organisation.
                  </p>
                </div>
                <Select
                  value={form.values.authType}
                  onValueChange={(val) => form.setValue("authType", val as "PASSWORD" | "OTP")}
                >
                  <SelectTrigger className="w-56">
                    <SelectValue />
                  </SelectTrigger>
                  <SelectContent>
                    <SelectItem value="PASSWORD" disabled={!form.values.passwordEnabled}>
                      Password (Standard)
                    </SelectItem>
                    <SelectItem value="OTP">One-Time Password (OTP)</SelectItem>
                  </SelectContent>
                </Select>
              </div>
            </div>

            {!form.values.passwordEnabled ? (
              <div className="rounded-lg border border-primary/20 bg-primary/5 p-4 text-sm text-foreground">
                <p className="font-medium text-sm">Passwordless Mode Active</p>
                <p className="text-xs text-muted-foreground mt-1">
                  Password credentials are disabled. Users sign in using one-time verification codes (OTP) sent to their registered email address or mobile phone number.
                </p>
              </div>
            ) : (
              <div className="space-y-4 pt-2">
                <div className="border-t pt-3 flex items-center justify-between">
                  <Label className="text-xs font-semibold uppercase tracking-wider text-muted-foreground">
                    Password Strength &amp; Expiration Rules (Enforced on Sign-up)
                  </Label>
                  <span className="text-xs text-muted-foreground">Default: min 6, max 72 chars</span>
                </div>
                <div className="grid grid-cols-2 gap-4">
                  <FormField
                    label="Minimum length"
                    htmlFor="ac-min"
                    error={form.errors.passwordMinLength}
                    hint="Default: 6 characters (enforced on new registrations)"
                  >
                    <Input
                      id="ac-min"
                      type="number"
                      min={1}
                      max={72}
                      value={form.values.passwordMinLength}
                      onChange={(e) => form.setValue("passwordMinLength", Number(e.target.value))}
                    />
                  </FormField>
                  <FormField
                    label="Maximum length"
                    htmlFor="ac-max"
                    error={form.errors.passwordMaxLength}
                    hint="Default: 72 characters (BCrypt limit)"
                  >
                    <Input
                      id="ac-max"
                      type="number"
                      min={1}
                      max={72}
                      value={form.values.passwordMaxLength}
                      onChange={(e) => form.setValue("passwordMaxLength", Number(e.target.value))}
                    />
                  </FormField>
                </div>
                <div className="grid grid-cols-2 gap-4">
                  <FormField
                    label="Expire after (days)"
                    htmlFor="ac-expiry"
                    error={form.errors.passwordExpirationDays}
                    hint="0 = passwords never expire"
                  >
                    <Input
                      id="ac-expiry"
                      type="number"
                      min={0}
                      max={3650}
                      value={form.values.passwordExpirationDays}
                      onChange={(e) => form.setValue("passwordExpirationDays", Number(e.target.value))}
                    />
                  </FormField>
                  <FormField
                    label="Reuse history (count)"
                    htmlFor="ac-history"
                    error={form.errors.passwordHistoryCount}
                    hint="0 = reuse allowed"
                  >
                    <Input
                      id="ac-history"
                      type="number"
                      min={0}
                      max={50}
                      value={form.values.passwordHistoryCount}
                      onChange={(e) => form.setValue("passwordHistoryCount", Number(e.target.value))}
                    />
                  </FormField>
                </div>
              </div>
            )}

            {form.submitError ? (
              <p className="rounded-md bg-destructive/10 px-3 py-2 text-sm text-destructive">
                {form.submitError}
              </p>
            ) : null}
            <div className="flex items-center justify-end gap-3 pt-4 border-t">
              <Button
                type="button"
                variant="outline"
                disabled={update.isPending}
                onClick={handleCancel}
                className="gap-1.5"
              >
                <X className="h-3.5 w-3.5" /> Cancel
              </Button>
              <Button type="submit" disabled={update.isPending} className="gap-2">
                {update.isPending ? <Loader2 className="animate-spin" /> : <Check className="h-3.5 w-3.5" />}
                Save changes
              </Button>
            </div>
          </form>
        )}
      </CardContent>
    </Card>
  );
}
