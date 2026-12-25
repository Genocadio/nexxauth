import type { ReactNode } from "react";
import { Badge } from "@/components/ui/badge";

interface PasswordPolicySummaryProps {
  passwordEnabled: boolean;
  authType: string;
  minLen: number;
  maxLen: number;
  expiryDays: number;
  historyCount: number;
}

/** The organisation's sign-in and password rules at a glance (the policy card when not editing). */
export function PasswordPolicySummary({
  passwordEnabled,
  authType,
  minLen,
  maxLen,
  expiryDays,
  historyCount,
}: PasswordPolicySummaryProps) {
  const notApplicable = "Not applicable";
  return (
    <div className="space-y-4">
      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-3">
        <PolicyTile
          title="Authentication Mode"
          value={
            !passwordEnabled
              ? "Passwordless (OTP only)"
              : authType === "OTP"
                ? "OTP Default (Passwords allowed)"
                : "Password (Standard)"
          }
          note={passwordEnabled ? "Password login enabled" : "Passwords disabled"}
        />
        <PolicyTile
          title="Password Length"
          badge={minLen === 6 && maxLen === 72 ? "Default" : undefined}
          value={passwordEnabled ? `${minLen} – ${maxLen} characters` : notApplicable}
          note={<>Enforced on sign-up &amp; password reset</>}
        />
        <PolicyTile
          title="Password Expiration"
          value={
            !passwordEnabled
              ? notApplicable
              : expiryDays === 0
                ? "Never expires"
                : `Every ${expiryDays} ${expiryDays === 1 ? "day" : "days"}`
          }
          note={expiryDays === 0 ? "Default (no forced rotation)" : "Rotation required after expiry"}
        />
        <PolicyTile
          title="Password Reuse History"
          value={
            !passwordEnabled
              ? notApplicable
              : historyCount === 0
                ? "Reuse allowed"
                : `Blocks last ${historyCount} ${historyCount === 1 ? "password" : "passwords"}`
          }
          note={historyCount === 0 ? "Default (no history check)" : "Checked on password change"}
        />
      </div>

      <div className="rounded-lg border border-border/60 bg-muted/10 px-3.5 py-2.5 text-xs text-muted-foreground">
        <strong className="font-medium text-foreground">Sign-up vs. Login enforcement:</strong>{" "}
        Minimum and maximum length rules ({minLen}–{maxLen} characters) are enforced when creating a new account or setting a new password. Existing accounts with older passwords can always sign in without disruption.
      </div>
    </div>
  );
}

function PolicyTile({ title, badge, value, note }: { title: string; badge?: string; value: string; note: ReactNode }) {
  return (
    <div className="rounded-lg border bg-muted/20 p-3.5 space-y-1">
      <div className="flex items-center justify-between">
        <span className="text-xs text-muted-foreground">{title}</span>
        {badge ? (
          <Badge variant="outline" className="text-[10px] px-1.5 py-0">
            {badge}
          </Badge>
        ) : null}
      </div>
      <p className="text-sm font-semibold text-foreground">{value}</p>
      <span className="text-[11px] text-muted-foreground block">{note}</span>
    </div>
  );
}
