"use client";

import { useState } from "react";
import type { useUpdateOrgAuthConfig } from "@/hooks/mutations";
import type { OrganisationAuthConfigResponse } from "@/types/api";
import { EXISTING_ACCOUNT_IMPACT, type PendingVerificationFlag } from "./verification-impact";

/**
 * Turning the verification and 2FA switches on and off. A switch that would
 * change what existing accounts must do is not applied straight away: it
 * becomes `pendingFlag`, for the confirmation dialog, unless the
 * organisation is known to have no accounts yet.
 */
export function useVerificationToggles(
  update: ReturnType<typeof useUpdateOrgAuthConfig>,
  data: OrganisationAuthConfigResponse | undefined,
  noExistingAccounts: boolean,
) {
  const [pendingFlag, setPendingFlag] = useState<PendingVerificationFlag | null>(null);
  const [enforceExisting, setEnforceExisting] = useState(false);
  const [enforceNew, setEnforceNew] = useState(false);
  // Days existing accounts get before a required verification blocks sign-in (0: right away).
  const [graceDays, setGraceDays] = useState(0);

  const toggleFlag = (key: string, value: unknown) => {
    if (!data) return;
    if (key === "requireEmailVerificationOnRegister" && value === true && !data.emailVerificationEnabled) {
      if (!noExistingAccounts) {
        setEnforceExisting(false);
        setEnforceNew(true);
        setPendingFlag("emailVerificationEnabled");
        return;
      }
      update
        .mutateAsync({ emailVerificationEnabled: true, requireEmailVerificationOnRegister: true })
        .catch(() => undefined);
      return;
    }
    if (key === "requirePhoneVerificationOnRegister" && value === true && !data.phoneVerificationEnabled) {
      if (!noExistingAccounts) {
        setEnforceExisting(false);
        setEnforceNew(true);
        setPendingFlag("phoneVerificationEnabled");
        return;
      }
      update
        .mutateAsync({ phoneVerificationEnabled: true, requirePhoneVerificationOnRegister: true })
        .catch(() => undefined);
      return;
    }
    if (key === "emailVerificationEnabled" && value === false && data.requireEmailVerificationOnRegister) {
      update
        .mutateAsync({ emailVerificationEnabled: false, requireEmailVerificationOnRegister: false })
        .catch(() => undefined);
      return;
    }
    if (key === "phoneVerificationEnabled" && value === false && data.requirePhoneVerificationOnRegister) {
      update
        .mutateAsync({ phoneVerificationEnabled: false, requirePhoneVerificationOnRegister: false })
        .catch(() => undefined);
      return;
    }

    // Fail closed: only skip the confirmation when the account list has
    // actually loaded and is empty. While it is loading (or failed) the
    // dialog must still appear — silently applying the change because
    // `users.data` is undefined was the previous behaviour.
    if (value === true && key in EXISTING_ACCOUNT_IMPACT && !noExistingAccounts) {
      setEnforceExisting(false);
      setEnforceNew(
        key === "emailVerificationEnabled"
          ? data.requireEmailVerificationOnRegister
          : key === "phoneVerificationEnabled"
            ? data.requirePhoneVerificationOnRegister
            : false,
      );
      setPendingFlag(key as PendingVerificationFlag);
      return;
    }
    update.mutateAsync({ [key]: value }).catch(() => undefined);
  };

  const confirmPendingFlag = async () => {
    if (!pendingFlag || !data) return;
    const key = pendingFlag;
    const shouldEnforceExisting = enforceExisting;
    const shouldEnforceNew = enforceNew;
    const grace = shouldEnforceExisting && graceDays > 0 ? { verificationGraceDays: graceDays } : {};
    setPendingFlag(null);
    setEnforceExisting(false);
    setGraceDays(0);
    try {
      if (key === "emailVerificationEnabled") {
        await update.mutateAsync({
          emailVerificationEnabled: true,
          ...(shouldEnforceExisting ? { enforceEmailVerificationForExistingUsers: true, ...grace } : {}),
          ...(shouldEnforceNew !== data.requireEmailVerificationOnRegister
            ? { requireEmailVerificationOnRegister: shouldEnforceNew }
            : {}),
        });
      } else if (key === "phoneVerificationEnabled") {
        await update.mutateAsync({
          phoneVerificationEnabled: true,
          ...(shouldEnforceExisting ? { enforcePhoneVerificationForExistingUsers: true, ...grace } : {}),
          ...(shouldEnforceNew !== data.requirePhoneVerificationOnRegister
            ? { requirePhoneVerificationOnRegister: shouldEnforceNew }
            : {}),
        });
      } else {
        await update.mutateAsync({ [key]: true });
      }
    } catch {
      return;
    }
  };

  return {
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
  };
}
