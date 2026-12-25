"use client";

import { WebhookDeliveriesCard } from "@/components/organisations/webhooks/webhook-deliveries-card";
import { WebhookReceiverCard } from "@/components/organisations/webhooks/webhook-receiver-card";
import { usePlatformRole } from "@/hooks/queries";
import type { OrganisationResponse } from "@/types/api";

/** Events posted to the organisation's own backend, and how each delivery went. */
export function OrgWebhooksTab({ platformSlug, org }: { platformSlug: string; org: OrganisationResponse }) {
  const canEdit = usePlatformRole() === "SUPER_USER";
  return (
    <div className="space-y-4">
      <div>
        <h2 className="text-base font-medium">Webhooks</h2>
        <p className="text-sm text-muted-foreground">
          Sign-ins, revoked sessions, new devices and payment changes, posted to your backend. Check each request&apos;s
          bearer token against this organisation&apos;s keys and its <code className="font-mono text-xs">bodySha256</code>.
        </p>
      </div>
      {/* Keyed by the saved URL so the form resets when it changes elsewhere. */}
      <WebhookReceiverCard
        key={org.webhookUrl ?? ""}
        platformSlug={platformSlug}
        organisationId={org.id}
        webhookUrl={org.webhookUrl}
        canEdit={canEdit}
      />
      <WebhookDeliveriesCard organisationId={org.id} canEdit={canEdit} />
    </div>
  );
}
