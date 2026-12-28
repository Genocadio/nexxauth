"use client";

import { Loader2 } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Checkbox } from "@/components/ui/checkbox";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog";
import {
  EXISTING_ACCOUNT_IMPACT,
  FLAG_LABELS,
  affectedSummary,
  type FlagImpact,
  type PendingVerificationFlag,
} from "./verification-impact";

interface EnableFlagDialogProps {
  flag: PendingVerificationFlag;
  accountsKnown: boolean;
  loadingAccounts: boolean;
  existingAccountCount: number;
  impact: FlagImpact | null;
  enforceExisting: boolean;
  onEnforceExistingChange: (value: boolean) => void;
  enforceNew: boolean;
  onEnforceNewChange: (value: boolean) => void;
  /** Days existing accounts get before the requirement blocks sign-in; 0 is right away. */
  graceDays: number;
  onGraceDaysChange: (days: number) => void;
  saving: boolean;
  onCancel: () => void;
  onConfirm: () => void;
}

/** Confirms turning on a verification or 2FA switch, showing what it does to the accounts that already exist. */
export function EnableFlagDialog({
  flag,
  accountsKnown,
  loadingAccounts,
  existingAccountCount,
  impact,
  enforceExisting,
  onEnforceExistingChange,
  enforceNew,
  onEnforceNewChange,
  graceDays,
  onGraceDaysChange,
  saving,
  onCancel,
  onConfirm,
}: EnableFlagDialogProps) {
  return (
    <Dialog open onOpenChange={(open) => !open && onCancel()}>
      <DialogContent className="sm:max-w-md">
        <DialogHeader>
          <DialogTitle>Enable {FLAG_LABELS[flag]}?</DialogTitle>
          <DialogDescription className="space-y-2">
            {accountsKnown ? (
              <>
                <span className="block">
                  This organisation already has {existingAccountCount}{" "}
                  {existingAccountCount === 1 ? "account" : "accounts"}.
                </span>
                {impact ? (
                  <span className="block">
                    {affectedSummary(flag, impact, existingAccountCount, enforceExisting)}
                  </span>
                ) : null}
              </>
            ) : (
              <span className="block">
                {loadingAccounts
                  ? "Loading the existing account list…"
                  : "The existing account list could not be loaded, so the impact on current accounts cannot be shown."}
              </span>
            )}
            <span className="block">{EXISTING_ACCOUNT_IMPACT[flag]}</span>
          </DialogDescription>
        </DialogHeader>

        {flag !== "twoFactorEnabled" ? (
          <div className="space-y-3 rounded-lg border bg-muted/30 p-3 text-sm">
            <label className="flex items-start gap-2.5 cursor-pointer">
              <Checkbox
                id="enforce-existing-verification"
                checked={enforceExisting}
                onCheckedChange={(checked) => onEnforceExistingChange(!!checked)}
                className="mt-0.5"
              />
              <div className="space-y-0.5">
                <span className="font-medium leading-none">
                  Require verification for existing unverified accounts
                </span>
                <p className="text-xs text-muted-foreground">
                  When unchecked (optional), existing accounts receive a normal access + refresh token with the{" "}
                  <code className="font-mono">
                    {flag === "emailVerificationEnabled" ? "VERIFY_EMAIL" : "VERIFY_PHONE"}
                  </code>{" "}
                  action. When checked (mandatory), they receive a short-lived action token until verified.
                </p>
              </div>
            </label>
            {enforceExisting ? (
              <div className="flex items-center justify-between gap-3 pl-6">
                <span className="text-xs text-muted-foreground">
                  {graceDays > 0
                    ? "Until then they keep their sessions and are told the deadline (REQUIRED_SOON)."
                    : "They are signed out and must verify at their next sign-in."}
                </span>
                <Select value={String(graceDays)} onValueChange={(v) => onGraceDaysChange(Number(v))}>
                  <SelectTrigger className="h-8 w-36 text-xs" aria-label="When the requirement starts">
                    <SelectValue />
                  </SelectTrigger>
                  <SelectContent>
                    <SelectItem value="0">Right away</SelectItem>
                    <SelectItem value="7">In 7 days</SelectItem>
                    <SelectItem value="14">In 14 days</SelectItem>
                    <SelectItem value="30">In 30 days</SelectItem>
                  </SelectContent>
                </Select>
              </div>
            ) : null}

            <label className="flex items-start gap-2.5 cursor-pointer border-t pt-2.5">
              <Checkbox
                id="enforce-new-verification"
                checked={enforceNew}
                onCheckedChange={(checked) => onEnforceNewChange(!!checked)}
                className="mt-0.5"
              />
              <div className="space-y-0.5">
                <span className="font-medium leading-none">
                  Require verification for new registrations
                </span>
                <p className="text-xs text-muted-foreground">
                  When unchecked (optional), new accounts receive a normal access + refresh token with the{" "}
                  <code className="font-mono">
                    {flag === "emailVerificationEnabled" ? "VERIFY_EMAIL" : "VERIFY_PHONE"}
                  </code>{" "}
                  action. When checked (mandatory), new registrations receive a short-lived action token until verified.
                </p>
              </div>
            </label>
          </div>
        ) : null}

        <DialogFooter>
          <Button variant="outline" onClick={() => onCancel()} disabled={saving}>
            Cancel
          </Button>
          <Button
            variant={
              flag === "twoFactorEnabled" || enforceExisting || enforceNew
                ? "destructive"
                : "default"
            }
            onClick={onConfirm}
            disabled={saving || loadingAccounts}
            className="gap-2"
          >
            {saving ? <Loader2 className="animate-spin" /> : null}
            {flag === "twoFactorEnabled"
              ? "Enable for existing accounts"
              : enforceExisting && enforceNew
                ? "Enable & require for all accounts"
                : enforceExisting
                  ? "Enable & require for existing accounts"
                  : enforceNew
                    ? "Enable & require on register"
                    : "Enable (optional)"}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}
