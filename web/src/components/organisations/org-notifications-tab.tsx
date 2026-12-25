"use client";

import { useState } from "react";
import { Badge } from "@/components/ui/badge";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import type { NotificationDelivery, NotificationPurpose, NotificationStatus } from "@/api/notifications";
import { useNotificationDeliveries } from "@/hooks/use-notifications";
import { getErrorMessage } from "@/types/errors";

const STATUS_VARIANT = { DELIVERED: "default", SENT: "secondary", FAILED: "destructive" } as const;

const STATUS_HINT: Record<NotificationStatus, string> = {
  SENT: "Accepted by the provider; not confirmed",
  DELIVERED: "Confirmed by the provider",
  FAILED: "Not delivered",
};

const PURPOSE_LABELS: Record<NotificationPurpose, string> = {
  EMAIL_VERIFICATION: "Email verification",
  PHONE_VERIFICATION: "Phone verification",
  PASSWORD_RESET: "Password reset",
  LOGIN_OTP: "Sign-in code",
  TWO_FACTOR: "Two-step code",
};

type StatusFilter = NotificationStatus | "ALL";

export function OrgNotificationsTab({ organisationId }: { organisationId: number }) {
  const [status, setStatus] = useState<StatusFilter>("ALL");
  const deliveries = useNotificationDeliveries(organisationId, status === "ALL" ? {} : { status });

  return (
    <div className="space-y-4">
      <div>
        <h2 className="text-base font-medium">Notifications</h2>
        <p className="text-sm text-muted-foreground">
          Codes and links sent to this organisation&apos;s users. Its backend can read the same list with a server
          client: <code className="font-mono text-xs">GET /organisations/notifications</code>.
        </p>
      </div>
      <Card>
        <CardHeader className="flex flex-row items-start justify-between gap-3">
          <div>
            <CardTitle className="text-base">Recent deliveries</CardTitle>
            <CardDescription>
              Many SMS and email providers never confirm delivery, so &ldquo;sent&rdquo; is often the last word.
            </CardDescription>
          </div>
          <Select value={status} onValueChange={(v) => setStatus(v as StatusFilter)}>
            <SelectTrigger className="w-36" aria-label="Filter by status"><SelectValue /></SelectTrigger>
            <SelectContent>
              <SelectItem value="ALL">All</SelectItem>
              <SelectItem value="SENT">Sent</SelectItem>
              <SelectItem value="DELIVERED">Delivered</SelectItem>
              <SelectItem value="FAILED">Failed</SelectItem>
            </SelectContent>
          </Select>
        </CardHeader>
        <CardContent>
          {deliveries.isLoading ? <p className="text-sm text-muted-foreground">Loading…</p>
            : deliveries.error ? <p className="text-sm text-destructive">{getErrorMessage(deliveries.error)}</p>
            : <DeliveryTable rows={deliveries.data?.content ?? []} />}
        </CardContent>
      </Card>
    </div>
  );
}

function DeliveryTable({ rows }: { rows: NotificationDelivery[] }) {
  if (rows.length === 0) return <p className="text-sm text-muted-foreground">Nothing sent yet.</p>;
  return (
    <Table>
      <TableHeader>
        <TableRow>
          <TableHead>When</TableHead>
          <TableHead>Purpose</TableHead>
          <TableHead>To</TableHead>
          <TableHead>Status</TableHead>
        </TableRow>
      </TableHeader>
      <TableBody>
        {rows.map((d) => (
          <TableRow key={d.id}>
            <TableCell className="whitespace-nowrap text-xs">{new Date(d.createdAt).toLocaleString()}</TableCell>
            <TableCell>{PURPOSE_LABELS[d.purpose]} · {d.delivery === "LINK" ? "link" : "code"}</TableCell>
            <TableCell className="font-mono text-xs">{d.channel.toLowerCase()} · {d.recipient}</TableCell>
            <TableCell>
              <Badge variant={STATUS_VARIANT[d.status]} title={STATUS_HINT[d.status]}>{d.status.toLowerCase()}</Badge>
              <p className="mt-1 text-xs text-muted-foreground">{d.failureReason ?? STATUS_HINT[d.status]}</p>
            </TableCell>
          </TableRow>
        ))}
      </TableBody>
    </Table>
  );
}
