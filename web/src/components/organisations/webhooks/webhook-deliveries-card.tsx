"use client";

import { useState } from "react";
import { RotateCw } from "lucide-react";
import { PageControls } from "@/components/shared/page-controls";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import type { WebhookDelivery, WebhookStatus } from "@/api/webhooks";
import { useRedeliverWebhook, useWebhookDeliveries, useWebhookEndpoints } from "@/hooks/use-webhooks";
import { formatDateTime } from "@/lib/constants";
import { getErrorMessage } from "@/types/errors";
import { WebhookDeliveryDialog } from "./webhook-delivery-dialog";
import { WEBHOOK_STATUS_HINT, WEBHOOK_STATUS_VARIANT } from "./webhook-status";

const PAGE_SIZE = 20;
type StatusFilter = WebhookStatus | "ALL";

/** Recent deliveries, newest first, with their details and a way to send one again. */
export function WebhookDeliveriesCard({ organisationId, canEdit }: { organisationId: number; canEdit: boolean }) {
  const [status, setStatus] = useState<StatusFilter>("ALL");
  const [endpoint, setEndpoint] = useState<string>("ALL");
  const endpoints = useWebhookEndpoints(organisationId);
  const [page, setPage] = useState(0);
  const [openId, setOpenId] = useState<number | null>(null);
  const deliveries = useWebhookDeliveries(organisationId, {
    status: status === "ALL" ? undefined : status,
    endpointId: endpoint === "ALL" ? undefined : Number(endpoint),
    page,
    size: PAGE_SIZE,
  });
  const redeliver = useRedeliverWebhook(organisationId);

  return (
    <Card>
      <CardHeader className="flex flex-row items-start justify-between gap-3">
        <div>
          <CardTitle className="text-base">Deliveries</CardTitle>
          <CardDescription>
            Failed attempts are retried for about a day. Receivers should drop repeats by event id.
          </CardDescription>
        </div>
        <div className="flex gap-2">
        {endpoints.data && endpoints.data.endpoints.length > 1 ? (
          <Select
            value={endpoint}
            onValueChange={(v) => {
              setEndpoint(v);
              setPage(0);
            }}
          >
            <SelectTrigger className="w-40" aria-label="Filter by endpoint"><SelectValue /></SelectTrigger>
            <SelectContent>
              <SelectItem value="ALL">All endpoints</SelectItem>
              {endpoints.data.endpoints.map((e) => (
                <SelectItem key={e.id} value={String(e.id)}>{e.name}</SelectItem>
              ))}
            </SelectContent>
          </Select>
        ) : null}
        <Select
          value={status}
          onValueChange={(v) => {
            setStatus(v as StatusFilter);
            setPage(0);
          }}
        >
          <SelectTrigger className="w-36" aria-label="Filter by status"><SelectValue /></SelectTrigger>
          <SelectContent>
            <SelectItem value="ALL">All</SelectItem>
            <SelectItem value="PENDING">Pending</SelectItem>
            <SelectItem value="DELIVERED">Delivered</SelectItem>
            <SelectItem value="FAILED">Failed</SelectItem>
          </SelectContent>
        </Select>
        </div>
      </CardHeader>
      <CardContent className="space-y-3">
        {deliveries.isLoading ? <p className="text-sm text-muted-foreground">Loading…</p> : null}
        {deliveries.error ? <p className="text-sm text-destructive">{getErrorMessage(deliveries.error)}</p> : null}
        {deliveries.data && deliveries.data.content.length === 0 ? (
          <p className="text-sm text-muted-foreground">No webhooks sent yet.</p>
        ) : null}
        {deliveries.data && deliveries.data.content.length > 0 ? (
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>Event</TableHead>
                <TableHead>Endpoint</TableHead>
                <TableHead>Status</TableHead>
                <TableHead className="text-right">Attempts</TableHead>
                <TableHead>Created</TableHead>
                <TableHead>Last error</TableHead>
                <TableHead className="sr-only">Actions</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {deliveries.data.content.map((d) => (
                <DeliveryRow
                  key={d.id}
                  delivery={d}
                  canRedeliver={canEdit && d.status !== "PENDING"}
                  redelivering={redeliver.isPending && redeliver.variables === d.id}
                  onOpen={() => setOpenId(d.id)}
                  onRedeliver={() => redeliver.mutate(d.id)}
                />
              ))}
            </TableBody>
          </Table>
        ) : null}
        <PageControls page={deliveries.data?.page} onPageChange={setPage} />
      </CardContent>
      <WebhookDeliveryDialog organisationId={organisationId} deliveryId={openId} onClose={() => setOpenId(null)} />
    </Card>
  );
}

function DeliveryRow({
  delivery: d,
  canRedeliver,
  redelivering,
  onOpen,
  onRedeliver,
}: {
  delivery: WebhookDelivery;
  canRedeliver: boolean;
  redelivering: boolean;
  onOpen: () => void;
  onRedeliver: () => void;
}) {
  return (
    <TableRow>
      <TableCell>
        <button type="button" onClick={onOpen} className="font-mono text-xs underline-offset-4 hover:underline">
          {d.event}
        </button>
      </TableCell>
      <TableCell className="max-w-40 truncate text-xs" title={d.receiver}>{d.receiver}</TableCell>
      <TableCell>
        <Badge variant={WEBHOOK_STATUS_VARIANT[d.status]} title={WEBHOOK_STATUS_HINT[d.status]}>{d.status}</Badge>
      </TableCell>
      <TableCell className="text-right tabular-nums">{d.attempts}</TableCell>
      <TableCell className="whitespace-nowrap text-xs">{formatDateTime(d.createdAt)}</TableCell>
      <TableCell className="max-w-56 truncate font-mono text-xs text-muted-foreground" title={d.lastError ?? undefined}>
        {d.lastError ?? "—"}
      </TableCell>
      <TableCell className="text-right">
        {canRedeliver ? (
          <Button variant="ghost" size="sm" disabled={redelivering} onClick={onRedeliver}>
            <RotateCw /> Send again
          </Button>
        ) : null}
      </TableCell>
    </TableRow>
  );
}
