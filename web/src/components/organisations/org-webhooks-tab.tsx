"use client";

import { WebhookDeliveriesCard } from "@/components/organisations/webhooks/webhook-deliveries-card";
import { WebhookEndpointsCard } from "@/components/organisations/webhooks/webhook-endpoints-card";
import { WebhookEventsCard } from "@/components/organisations/webhooks/webhook-events-card";
import { usePlatformRole } from "@/hooks/queries";
import type { OrganisationResponse } from "@/types/api";

/** Events posted to the organisation's own backend, and how each delivery went. */
export function OrgWebhooksTab({ org }: { org: OrganisationResponse }) {
  const canEdit = usePlatformRole() === "SUPER_USER";
  return (
    <div className="space-y-4">
      <div>
        <h2 className="text-base font-medium">Webhooks</h2>
        <p className="text-sm text-muted-foreground">
          Sign-ins, steps, payments and notification reports, posted to your backends. Check each request&apos;s
          bearer token against this organisation&apos;s keys and its <code className="font-mono text-xs">bodySha256</code>.
        </p>
      </div>
      <WebhookEndpointsCard organisationId={org.id} canEdit={canEdit} />
      <WebhookDeliveriesCard organisationId={org.id} canEdit={canEdit} />
      <WebhookEventsCard organisationId={org.id} />
    </div>
  );
}
