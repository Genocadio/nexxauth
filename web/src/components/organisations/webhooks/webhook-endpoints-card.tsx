"use client";

import { useState } from "react";
import { Pencil, Plus, Send, Trash2 } from "lucide-react";
import { ConfirmDialog } from "@/components/shared/confirm-dialog";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Switch } from "@/components/ui/switch";
import {
  useRemoveWebhookEndpoint,
  useTestWebhookEndpoint,
  useUpdateWebhookEndpoint,
  useWebhookEndpoints,
} from "@/hooks/use-webhooks";
import { canAddEndpoint, groupLabel, type WebhookEndpoint } from "@/lib/webhook-endpoints";
import { formatDateTime } from "@/lib/constants";
import { getErrorMessage } from "@/types/errors";
import { WebhookEndpointDialog } from "./webhook-endpoint-dialog";

/** Where the organisation's events go: up to five endpoints, each with the event groups it gets. */
export function WebhookEndpointsCard({ organisationId, canEdit }: { organisationId: number; canEdit: boolean }) {
  const list = useWebhookEndpoints(organisationId);
  const update = useUpdateWebhookEndpoint(organisationId);
  const remove = useRemoveWebhookEndpoint(organisationId);
  const test = useTestWebhookEndpoint(organisationId);
  const [editing, setEditing] = useState<WebhookEndpoint | null>(null);
  const [dialogOpen, setDialogOpen] = useState(false);
  const [removing, setRemoving] = useState<WebhookEndpoint | null>(null);

  const data = list.data;
  const open = (endpoint: WebhookEndpoint | null) => {
    setEditing(endpoint);
    setDialogOpen(true);
  };

  return (
    <Card>
      <CardHeader className="flex flex-row items-start justify-between gap-3">
        <div>
          <CardTitle className="text-base">Endpoints</CardTitle>
          <CardDescription>
            {data
              ? `Up to ${data.maxEndpoints} endpoints; each group of events goes to at most ${data.maxPerGroup} of them.`
              : "Where this organisation's events are posted."}
          </CardDescription>
        </div>
        {canEdit && data ? (
          <Button
            size="sm"
            className="gap-2"
            disabled={!canAddEndpoint(data)}
            title={canAddEndpoint(data) ? undefined : `At most ${data.maxEndpoints} endpoints`}
            onClick={() => open(null)}
          >
            <Plus /> Add endpoint
          </Button>
        ) : null}
      </CardHeader>
      <CardContent className="space-y-2">
        {list.isLoading ? <p className="text-sm text-muted-foreground">Loading…</p> : null}
        {list.error ? <p className="text-sm text-destructive">{getErrorMessage(list.error)}</p> : null}
        {data && data.endpoints.length === 0 ? (
          <p className="text-sm text-muted-foreground">
            No endpoints yet: events are not sent anywhere. Add one to receive them.
          </p>
        ) : null}
        {data?.endpoints.map((endpoint) => (
          <div key={endpoint.id} className="flex flex-col gap-3 rounded-lg border p-3 sm:flex-row sm:items-center">
            <div className="min-w-0 flex-1 space-y-1">
              <div className="flex items-center gap-2">
                <p className="truncate text-sm font-medium">{endpoint.name}</p>
                {endpoint.enabled ? null : <Badge variant="outline">Off</Badge>}
                {endpoint.enabled && endpoint.failingSince ? <Badge variant="destructive">Failing</Badge> : null}
              </div>
              <p className="truncate font-mono text-xs text-muted-foreground" title={endpoint.url}>
                {endpoint.url}
              </p>
              {endpoint.disabledReason ? (
                <p className="text-xs text-destructive">
                  {endpoint.disabledReason}. Fix the receiver, turn it back on, then send its failed deliveries again.
                </p>
              ) : endpoint.failingSince ? (
                <p className="text-xs text-amber-600 dark:text-amber-400">
                  Every delivery has failed since {formatDateTime(endpoint.failingSince)}; it is turned off if this
                  goes on for 3 days.
                </p>
              ) : null}
              <div className="flex flex-wrap gap-1">
                {endpoint.groups.map((group) => (
                  <Badge key={group} variant="secondary" className="text-[11px]">
                    {groupLabel(group)}
                  </Badge>
                ))}
              </div>
            </div>
            {canEdit ? (
              <div className="flex items-center gap-1">
                <Switch
                  checked={endpoint.enabled}
                  aria-label={endpoint.enabled ? `Turn ${endpoint.name} off` : `Turn ${endpoint.name} on`}
                  disabled={update.isPending}
                  onCheckedChange={(enabled) => update.mutate({ endpointId: endpoint.id, body: { enabled } })}
                />
                <Button
                  variant="ghost"
                  size="icon"
                  aria-label={`Send a test event to ${endpoint.name}`}
                  title="Send test event"
                  disabled={test.isPending}
                  onClick={() => test.mutate(endpoint.id)}
                >
                  <Send />
                </Button>
                <Button variant="ghost" size="icon" aria-label={`Edit ${endpoint.name}`} onClick={() => open(endpoint)}>
                  <Pencil />
                </Button>
                <Button
                  variant="ghost"
                  size="icon"
                  aria-label={`Remove ${endpoint.name}`}
                  className="text-destructive hover:text-destructive"
                  onClick={() => setRemoving(endpoint)}
                >
                  <Trash2 />
                </Button>
              </div>
            ) : null}
          </div>
        ))}
      </CardContent>
      {data ? (
        <WebhookEndpointDialog
          organisationId={organisationId}
          list={data}
          editing={editing}
          open={dialogOpen}
          onOpenChange={setDialogOpen}
        />
      ) : null}
      <ConfirmDialog
        open={removing !== null}
        onOpenChange={(next) => !next && setRemoving(null)}
        title={`Remove ${removing?.name ?? "endpoint"}?`}
        description="It gets no more events, and deliveries still waiting for it stop. Past deliveries stay in the list."
        confirmLabel="Remove"
        pending={remove.isPending}
        onConfirm={async () => {
          if (removing) await remove.mutateAsync(removing.id);
          setRemoving(null);
        }}
      />
    </Card>
  );
}
