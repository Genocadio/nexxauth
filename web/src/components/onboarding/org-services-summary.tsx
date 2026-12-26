"use client";

import { useNexxnotifyStatus } from "@/hooks/queries";
import { useNexxpayStatus } from "@/hooks/use-nexxpay";

/**
 * The organisation's last setup step: besides NexxAuth, which the wizard has
 * just configured, what the other services offer it and where to find them.
 */
export function OrgServicesSummary() {
  const notify = useNexxnotifyStatus();
  const pay = useNexxpayStatus();
  const notifyStatus = notify.isLoading ? "Checking" : notify.data?.available ? "Available" : "Unavailable";

  const rows = [
    { name: "NexxAuth", status: "Set up", where: "NexxAuth tab: users, roles, sessions, keys and sign-in rules." },
    { name: "NexxNotify", status: notifyStatus, where: "NexxNotify tab: deliveries and message templates." },
    { name: "NexxPay", status: pay === "Coming soon" ? "Not enabled" : pay, where: "NexxPay tab: payment methods and payments." },
  ];

  return (
    <div className="rounded-lg border p-3">
      <p className="text-sm font-medium">Services for this organisation</p>
      <ul className="mt-2 space-y-1.5">
        {rows.map((row) => (
          <li key={row.name} className="flex flex-wrap items-baseline justify-between gap-x-3 text-xs">
            <span>
              <span className="font-medium text-foreground">{row.name}</span>{" "}
              <span className="text-muted-foreground">— {row.where}</span>
            </span>
            <span className="text-muted-foreground">{row.status}</span>
          </li>
        ))}
      </ul>
    </div>
  );
}
