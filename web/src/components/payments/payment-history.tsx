"use client";

import type { PaymentEvent, PaymentEventSource } from "@/api/nexxpay";
import { usePaymentEvents } from "@/hooks/use-nexxpay";
import { getErrorMessage } from "@/types/errors";

const SOURCE_LABELS: Record<PaymentEventSource, string> = {
  API: "requested",
  PROVIDER: "provider answered",
  STATUS_CHECK: "status check",
  SYSTEM: "Nexxpay",
};

/** Every status a payment reached, oldest first, and why. */
export function PaymentHistory({ organisationId, paymentId }: { organisationId: number; paymentId: number }) {
  const events = usePaymentEvents(organisationId, paymentId);
  if (events.isLoading) return <p className="text-xs text-muted-foreground">Loading history…</p>;
  if (events.error) return <p className="text-xs text-destructive">{getErrorMessage(events.error)}</p>;
  return <PaymentEventList events={events.data ?? []} />;
}

/** A payment's events as a list; for any source of them (a tenant's, or the system owner's view). */
export function PaymentEventList({ events }: { events: PaymentEvent[] }) {
  return (
    <ol className="space-y-1 text-xs" aria-label="Payment history">
      {events.map((e) => (
        <li key={`${e.at}-${e.status}`} className="flex flex-wrap gap-x-2">
          <span className="font-mono text-muted-foreground">{new Date(e.at).toLocaleString()}</span>
          <span className="font-medium">{e.status.toLowerCase()}</span>
          <span className="text-muted-foreground">· {SOURCE_LABELS[e.source]}</span>
          {e.message ? <span>— {e.message}</span> : null}
        </li>
      ))}
    </ol>
  );
}
