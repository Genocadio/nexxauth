"use client";

import {
  Bell,
  Eye,
  KeyRound,
  Mail,
  MessageSquare,
  ShieldCheck,
  Smartphone,
} from "lucide-react";
import { ErrorState } from "@/components/shared/error-state";
import { TableSkeleton } from "@/components/shared/loading";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Label } from "@/components/ui/label";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { useUpdateOrgAuthConfig } from "@/hooks/mutations";
import { useOrgAuthConfig, useOrgNotifyChannels, useOrgUserSummary } from "@/hooks/queries";
import { blockReason, channelBlock } from "@/lib/notify-channels";
import type { OrgSettingsTabProps } from "./types";
import { EnableFlagDialog } from "./enable-flag-dialog";
import { AddressVerificationRow } from "./address-verification-row";
import { FeatureToggleRow } from "./feature-toggle-row";
import { useVerificationToggles } from "./use-verification-toggles";
import { impactOf, liveAccounts } from "./verification-impact";

// ---------------------------------------------------------------------------
// Auth: Verification & Multi-Factor Features
// ---------------------------------------------------------------------------

/** How a requested code is tied to the IP that asked for it. */
const IP_BINDING_LABELS: Record<string, string> = {
  EXACT: "Same IP",
  NETWORK: "Same network",
  OFF: "Off",
};

interface VerificationFeaturesCardProps extends OrgSettingsTabProps {
  onNavigateToNotifications: () => void;
  nexxnotifyAvailable: boolean;
  nexxnotifyChecking: boolean;
}

export function VerificationFeaturesCard({
  platformSlug,
  organisationId,
  onNavigateToNotifications,
  nexxnotifyAvailable,
  nexxnotifyChecking,
}: VerificationFeaturesCardProps) {
  const config = useOrgAuthConfig(organisationId);
  const channels = useOrgNotifyChannels(organisationId);
  const update = useUpdateOrgAuthConfig(platformSlug, organisationId);
  const users = useOrgUserSummary(organisationId);
  const accountsKnown = users.isSuccess;
  const existingAccountCount = users.data ? liveAccounts(users.data) : 0;
  const {
    pendingFlag,
    setPendingFlag,
    enforceExisting,
    setEnforceExisting,
    enforceNew,
    setEnforceNew,
    graceDays,
    setGraceDays,
    toggleFlag,
    confirmPendingFlag,
  } = useVerificationToggles(update, config.data, accountsKnown && existingAccountCount === 0);

  if (config.isLoading) return <TableSkeleton rows={4} columns={2} />;
  if (config.isError || !config.data)
    return <ErrorState error={config.error ?? new Error("Auth config not found")} onRetry={() => config.refetch()} />;

  const data = config.data;
  const locked = nexxnotifyChecking || !nexxnotifyAvailable || !data.verificationServiceAvailable;
  // A feature can be turned on only where its channel can send; one already on
  // can always be turned off.
  const emailBlock = channelBlock(channels.data, "EMAIL");
  const smsBlock = channelBlock(channels.data, "SMS");
  const emailOff = emailBlock !== null && emailBlock !== undefined;
  const smsOff = smsBlock !== null && smsBlock !== undefined;
  const offUnless = (canSend: boolean, checked: boolean) => locked || update.isPending || (!canSend && !checked);

  const accountSummary = users.data;
  const impact = pendingFlag && accountSummary ? impactOf(pendingFlag, accountSummary) : null;
  const unverifiedEmailNeedingEnforcement = accountSummary?.emailUnverifiedNotRequired ?? 0;
  const unverifiedPhoneNeedingEnforcement = accountSummary?.phoneUnverifiedNotRequired ?? 0;

  // Codes are sent for any of these: only then does their IP check matter.
  const usesCodes = Boolean(data && (data.otpLoginEnabled || data.emailVerificationEnabled
    || data.phoneVerificationEnabled || data.passwordResetEnabled || data.twoFactorEnabled));
  const hasActiveNotifications =
    data.emailVerificationEnabled ||
    data.phoneVerificationEnabled ||
    data.passwordResetEnabled ||
    data.otpLoginEnabled ||
    data.twoFactorEnabled ||
    data.requireEmailVerificationOnRegister ||
    data.requirePhoneVerificationOnRegister;

  return (
    <Card>
      <CardHeader>
        <div className="flex items-center justify-between">
          <div>
            <CardTitle className="flex items-center gap-2 text-base">
              <ShieldCheck className="h-4 w-4 text-primary" /> Verification & Security Features
            </CardTitle>
            <CardDescription>
              Control email/SMS verification, one-time passwords (OTP), password resets, and 2FA for this organisation.
            </CardDescription>
          </div>
          {data.verificationServiceAvailable ? (
            <Badge variant="outline" className="border-success/30 bg-success/10 text-success">
              Notification Service Active
            </Badge>
          ) : (
            <Badge variant="outline" className="border-warning/30 bg-warning/10 text-warning">
              Notifier Not Configured
            </Badge>
          )}
        </div>
      </CardHeader>
      <CardContent className="space-y-4">
        {locked ? (
          <div className="rounded-md border border-warning/40 bg-warning/10 px-3 py-2 text-sm">
            <p className="font-medium text-warning">
              {nexxnotifyChecking ? "Checking Nexxnotify service..." : "Nexxnotify service unavailable"}
            </p>
            <p className="text-xs text-muted-foreground">
              {nexxnotifyChecking
                ? "Verifying the notification service status."
                : "Notification features are disabled because Nexxnotify is not configured or not running. Configure NEXXNOTIFY_URL in backend env and make sure the service is healthy."}
            </p>
          </div>
        ) : null}

        {!locked && (emailBlock || smsBlock) ? (
          <div className="rounded-md border border-warning/40 bg-warning/10 px-3 py-2 text-sm">
            <p className="font-medium text-warning">Some features cannot be turned on</p>
            <ul className="text-xs text-muted-foreground">
              {emailBlock ? <li>{blockReason("EMAIL", emailBlock)}: email verification needs it.</li> : null}
              {smsBlock ? <li>{blockReason("SMS", smsBlock)}: phone verification needs it.</li> : null}
              {emailBlock && smsBlock ? <li>Password reset, OTP sign-in and 2FA need email or SMS.</li> : null}
            </ul>
          </div>
        ) : null}

        <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
          <AddressVerificationRow
            label="Email Verification"
            icon={Mail}
            description="Allows users to verify their email address via OTP or link. When optional, unverified accounts receive normal tokens with"
            action="VERIFY_EMAIL"
            enabled={data.emailVerificationEnabled}
            mandatoryOnRegister={data.requireEmailVerificationOnRegister}
            unverifiedNotRequired={unverifiedEmailNeedingEnforcement}
            disabled={offUnless(!emailOff, data.emailVerificationEnabled)}
            onToggle={(v) => toggleFlag("emailVerificationEnabled", v)}
            onRequireForExisting={() => {
              setEnforceExisting(true);
              setEnforceNew(data.requireEmailVerificationOnRegister);
              setPendingFlag("emailVerificationEnabled");
            }}
          />

          <FeatureToggleRow
            label="Verify Email on Register (Mandatory)"
            description="Requires newly registered users to verify email before receiving full tokens (issues a short-lived action token until verified)."
            checked={data.requireEmailVerificationOnRegister}
            disabled={offUnless(!emailOff, data.requireEmailVerificationOnRegister)}
            onCheckedChange={(v) => toggleFlag("requireEmailVerificationOnRegister", v)}
          />

          <AddressVerificationRow
            label="Phone Verification"
            icon={Smartphone}
            description="Allows users to verify their mobile phone number via SMS OTP. When optional, unverified accounts receive normal tokens with"
            action="VERIFY_PHONE"
            enabled={data.phoneVerificationEnabled}
            mandatoryOnRegister={data.requirePhoneVerificationOnRegister}
            unverifiedNotRequired={unverifiedPhoneNeedingEnforcement}
            disabled={offUnless(!smsOff, data.phoneVerificationEnabled)}
            onToggle={(v) => toggleFlag("phoneVerificationEnabled", v)}
            onRequireForExisting={() => {
              setEnforceExisting(true);
              setEnforceNew(data.requirePhoneVerificationOnRegister);
              setPendingFlag("phoneVerificationEnabled");
            }}
          />

          <FeatureToggleRow
            label="Verify Phone on Register (Mandatory)"
            description="Requires newly registered users to verify phone number before receiving full tokens (issues a short-lived action token until verified)."
            checked={data.requirePhoneVerificationOnRegister}
            disabled={offUnless(!smsOff, data.requirePhoneVerificationOnRegister)}
            onCheckedChange={(v) => toggleFlag("requirePhoneVerificationOnRegister", v)}
          />

          <FeatureToggleRow
            label="Password Reset"
            icon={KeyRound}
            description="Allows users to self-serve reset forgotten passwords using OTP/link delivery."
            checked={data.passwordResetEnabled}
            disabled={offUnless(!emailOff || !smsOff, data.passwordResetEnabled)}
            onCheckedChange={(v) => toggleFlag("passwordResetEnabled", v)}
          />

          <FeatureToggleRow
            label="OTP Login"
            icon={MessageSquare}
            description="Allows passwordless sign-in using one-time verification codes sent over email/SMS."
            checked={data.otpLoginEnabled}
            disabled={offUnless(!emailOff || !smsOff, data.otpLoginEnabled)}
            onCheckedChange={(v) => toggleFlag("otpLoginEnabled", v)}
          />

          <FeatureToggleRow
            label="Two-Factor Authentication (2FA)"
            icon={ShieldCheck}
            description="Enforces a secondary OTP confirmation challenge on every password login."
            checked={data.twoFactorEnabled}
            disabled={offUnless(!emailOff || !smsOff, data.twoFactorEnabled)}
            onCheckedChange={(v) => toggleFlag("twoFactorEnabled", v)}
          />

          {/* Default Delivery Mode */}
          <div className="flex items-center justify-between gap-4 rounded-lg border p-3">
            <div className="space-y-1">
              <Label className="text-sm font-medium">Default Verification Mode</Label>
              <p className="text-xs text-muted-foreground">
                Deliver OTP code to type, or clickable magic link.
              </p>
            </div>
            <Select
              value={data.verificationMode || "OTP"}
              disabled={locked || update.isPending}
              onValueChange={(val) => toggleFlag("verificationMode", val)}
            >
              <SelectTrigger className="w-32">
                <SelectValue />
              </SelectTrigger>
              <SelectContent>
                <SelectItem value="OTP">Numeric OTP</SelectItem>
                <SelectItem value="LINK">Magic Link</SelectItem>
              </SelectContent>
            </Select>
          </div>

          {/* Where a requested code may be typed back from */}
          {usesCodes ? (
            <div className="flex items-center justify-between gap-4 rounded-lg border p-3">
              <div className="space-y-1">
                <Label htmlFor="code-ip-binding" className="text-sm font-medium">Code IP check</Label>
                <p className="text-xs text-muted-foreground">
                  A code is always sent back with the token it came with. This decides whether it must also come from the
                  IP that asked for it. Choose Same network if users on mobile data report refused codes.
                </p>
              </div>
              <Select
                value={data.codeIpBinding ?? "DEFAULT"}
                disabled={locked || update.isPending}
                onValueChange={(val) => toggleFlag("codeIpBinding", val)}
              >
                <SelectTrigger id="code-ip-binding" className="w-48">
                  <SelectValue />
                </SelectTrigger>
                <SelectContent>
                  <SelectItem value="DEFAULT">
                    Server default ({IP_BINDING_LABELS[data.defaultCodeIpBinding] ?? data.defaultCodeIpBinding})
                  </SelectItem>
                  <SelectItem value="EXACT">{IP_BINDING_LABELS.EXACT}</SelectItem>
                  <SelectItem value="NETWORK">{IP_BINDING_LABELS.NETWORK}</SelectItem>
                  <SelectItem value="OFF">{IP_BINDING_LABELS.OFF}</SelectItem>
                </SelectContent>
              </Select>
            </div>
          ) : null}
        </div>

        {hasActiveNotifications && (
          <div className="flex items-center justify-between rounded-lg border border-primary/20 bg-primary/5 p-4">
            <div className="flex items-center gap-3">
              <div className="rounded-full bg-primary/10 p-2 text-primary">
                <Bell className="h-5 w-5" />
              </div>
              <div>
                <p className="text-sm font-medium text-foreground">Customise Notification Templates</p>
                <p className="text-xs text-muted-foreground">
                  You have active verification workflows. You can preview and customize the email &amp; SMS messages sent to your users.
                </p>
              </div>
            </div>
            <Button variant="outline" size="sm" onClick={onNavigateToNotifications} className="gap-1.5 shrink-0">
              <Eye className="h-3.5 w-3.5" /> Manage Templates
            </Button>
          </div>
        )}
      </CardContent>

      {pendingFlag ? (
        <EnableFlagDialog
          flag={pendingFlag}
          accountsKnown={accountsKnown}
          loadingAccounts={users.isFetching}
          existingAccountCount={existingAccountCount}
          impact={impact}
          enforceExisting={enforceExisting}
          onEnforceExistingChange={setEnforceExisting}
          enforceNew={enforceNew}
          onEnforceNewChange={setEnforceNew}
          graceDays={graceDays}
          onGraceDaysChange={setGraceDays}
          saving={update.isPending}
          onCancel={() => setPendingFlag(null)}
          onConfirm={() => void confirmPendingFlag()}
        />
      ) : null}
    </Card>
  );
}
