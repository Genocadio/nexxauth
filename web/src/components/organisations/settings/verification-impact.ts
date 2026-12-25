import type { OrganisationUserSummaryResponse } from "@/types/api";

/** The account-wide switches whose effect on existing accounts is shown before they are turned on. */
export type PendingVerificationFlag =
  | "emailVerificationEnabled"
  | "phoneVerificationEnabled"
  | "twoFactorEnabled";

export const EXISTING_ACCOUNT_IMPACT: Record<PendingVerificationFlag, string> = {
  emailVerificationEnabled:
    "When optional (default), unverified accounts still receive a normal session (access + refresh token) alongside the VERIFY_EMAIL action. When mandatory is enforced, accounts receive a short-lived action token until their email is verified.",
  phoneVerificationEnabled:
    "When optional (default), unverified accounts still receive a normal session (access + refresh token) alongside the VERIFY_PHONE action. When mandatory is enforced, accounts receive a short-lived action token until their phone number is verified.",
  twoFactorEnabled:
    "Two-factor is enforced on the next login of every existing account that has an email address or phone number, where the code is sent. An account with neither cannot sign in at all until one is added.",
};

export const FLAG_LABELS: Record<PendingVerificationFlag, string> = {
  emailVerificationEnabled: "Email Verification",
  phoneVerificationEnabled: "Phone Verification",
  twoFactorEnabled: "Two-Factor Authentication",
};

/** How a flag change lands on the accounts that already exist.
 * `affected` are prompted or challenged; `blocked` cannot sign in at all. */
export type FlagImpact = { affected: number; blocked: number };

/** Live (not deleted) accounts: the ones a policy change reaches. */
export function liveAccounts(summary: OrganisationUserSummaryResponse): number {
  return summary.active + summary.deactivated;
}

export function impactOf(flag: PendingVerificationFlag, summary: OrganisationUserSummaryResponse): FlagImpact {
  if (flag === "twoFactorEnabled") {
    // Backend challenges every account that has an address to send the code to
    // (OrganisationAuthService#firstPendingLoginObligation); an account with
    // neither email nor phone is rejected outright.
    const blocked = summary.withoutAddress;
    return { affected: liveAccounts(summary) - blocked, blocked };
  }
  const affected = flag === "emailVerificationEnabled" ? summary.emailUnverified : summary.phoneUnverified;
  return { affected, blocked: 0 };
}

export function affectedSummary(
  flag: PendingVerificationFlag,
  { affected, blocked }: FlagImpact,
  total: number,
  enforceExisting = false,
): string {
  const accountLabel = total === 1 ? "account" : "accounts";
  if (flag === "twoFactorEnabled") {
    const parts = [
      `${affected} of ${total} existing ${accountLabel} will be asked for a second factor on their next login.`,
    ];
    if (blocked > 0) {
      parts.push(
        `${blocked} ${blocked === 1 ? "has" : "have"} neither an email address nor a phone number and cannot sign in at all.`,
      );
    }
    return parts.join(" ");
  }
  const address = flag === "emailVerificationEnabled" ? "email address" : "phone number";
  const actionName = flag === "emailVerificationEnabled" ? "VERIFY_EMAIL" : "VERIFY_PHONE";
  if (affected === 0) {
    return `No existing ${accountLabel} has an unverified ${address}, so nobody is asked to verify.`;
  }
  if (enforceExisting) {
    return `${affected} of ${total} existing ${accountLabel} ${
      affected === 1 ? "has" : "have"
    } an unverified ${address} and will be required to verify it on their next login (short action token, no refresh token until verified).`;
  }
  return `${affected} of ${total} existing ${accountLabel} ${
    affected === 1 ? "has" : "have"
  } an unverified ${address}. Verification remains optional for them: they keep signing in normally (full access + refresh token) with the ${actionName} action returned.`;
}
