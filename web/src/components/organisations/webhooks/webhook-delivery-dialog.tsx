"use client";

import { Badge } from "@/components/ui/badge";
import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { useWebhookDelivery } from "@/hooks/use-webhooks";
import { formatDateTime } from "@/lib/constants";
import { getErrorMessage } from "@/types/errors";
import { WEBHOOK_STATUS_VARIANT } from "./webhook-status";

interface WebhookDeliveryDialogProps {
  organisationId: number;
  deliveryId: number | null;
  onClose: () => void;
}

/** One delivery's attempts and the exact body sent, which the list leaves out. */
export function WebhookDeliveryDialog({ organisationId, deliveryId, onClose }: WebhookDeliveryDialogProps) {
  const delivery = useWebhookDelivery(organisationId, deliveryId);
  const d = delivery.data;

  return (
    <Dialog open={deliveryId !== null} onOpenChange={(open) => !open && onClose()}>
      <DialogContent className="sm:max-w-2xl">
        <DialogHeader>
          <DialogTitle className="font-mono text-base">{d?.event ?? "Webhook delivery"}</DialogTitle>
          <DialogDescription className="font-mono text-xs">{d?.eventId}</DialogDescription>
        </DialogHeader>
        {delivery.isLoading ? <p className="text-sm text-muted-foreground">Loading…</p> : null}
        {delivery.error ? <p className="text-sm text-destructive">{getErrorMessage(delivery.error)}</p> : null}
        {d ? (
          <div className="space-y-4">
            <dl className="grid grid-cols-2 gap-x-6 gap-y-2 text-[13px]">
              <Fact label="Endpoint">{d.receiver}</Fact>
              <Fact label="Status"><Badge variant={WEBHOOK_STATUS_VARIANT[d.status]}>{d.status}</Badge></Fact>
              <Fact label="Attempts">{d.attempts}</Fact>
              <Fact label="Created">{formatDateTime(d.createdAt)}</Fact>
              <Fact label="Last attempt">{formatDateTime(d.lastAttemptAt)}</Fact>
              <Fact label={d.deliveredAt ? "Delivered" : "Next attempt"}>
                {formatDateTime(d.deliveredAt ?? d.nextAttemptAt)}
              </Fact>
            </dl>
            {d.lastError ? (
              <p className="rounded-md bg-destructive/10 px-3 py-2 font-mono text-xs text-destructive">{d.lastError}</p>
            ) : null}
            <div className="space-y-1.5">
              <p className="text-[12px] font-medium text-muted-foreground">Body sent</p>
              <pre className="max-h-72 overflow-auto rounded-md border bg-muted p-3 font-mono text-xs">
                {prettyJson(d.payload)}
              </pre>
            </div>
          </div>
        ) : null}
      </DialogContent>
    </Dialog>
  );
}

function Fact({ label, children }: { label: string; children: React.ReactNode }) {
  return (
    <div>
      <dt className="text-[12px] text-muted-foreground">{label}</dt>
      <dd>{children}</dd>
    </div>
  );
}

/** The body as sent, indented when it is JSON (it always should be). */
function prettyJson(payload: string | null): string {
  if (!payload) return "—";
  try {
    return JSON.stringify(JSON.parse(payload), null, 2);
  } catch {
    // Not JSON: show it exactly as it was sent.
    return payload;
  }
}
